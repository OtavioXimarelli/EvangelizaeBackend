package org.evangelizae.api.liturgy.sync;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import org.evangelizae.api.config.AppProperties;
import org.evangelizae.api.liturgy.service.LiturgyDayNotFoundException;
import org.evangelizae.api.liturgy.service.LiturgyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import io.micrometer.core.instrument.MeterRegistry;
import tools.jackson.databind.ObjectMapper;

@Service
public class LiturgySyncService {

    public static final ZoneId SOURCE_ZONE = ZoneId.of("America/Sao_Paulo");

    private static final Logger log = LoggerFactory.getLogger(LiturgySyncService.class);

    private final DailyLiturgyClient client;
    private final LiturgiaDiariaMapper mapper;
    private final LiturgyService liturgyService;
    private final RawLiturgySnapshotRepository snapshots;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final AppProperties.Liturgy.Sync sync;
    private final SyncState state;
    private final MeterRegistry meterRegistry;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public LiturgySyncService(DailyLiturgyClient client, LiturgiaDiariaMapper mapper,
                              LiturgyService liturgyService, RawLiturgySnapshotRepository snapshots,
                              ObjectMapper objectMapper, Clock clock, AppProperties properties,
                              SyncState state, MeterRegistry meterRegistry) {
        this.client = client;
        this.mapper = mapper;
        this.liturgyService = liturgyService;
        this.snapshots = snapshots;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.sync = properties.liturgy().sync();
        this.state = state;
        this.meterRegistry = meterRegistry;
    }

    public SyncSummary runOnce() {
        if (!running.compareAndSet(false, true)) {
            log.info("liturgy sync: previous run still in progress, skipping");
            return SyncSummary.skippedRun();
        }
        try {
            var today = LocalDate.ofInstant(clock.instant(), SOURCE_ZONE);
            var from = today.minusDays(sync.windowBeforeDays());
            var to = today.plusDays(sync.windowAfterDays());
            int created = 0, updated = 0, skipped = 0, failed = 0;

            for (var date = from; !date.isAfter(to); date = date.plusDays(1)) {
                try {
                    var fetchedAt = Instant.now(clock);
                    var url = urlFor(date);
                    var response = client.fetchDay(date);
                    var rawBody = objectMapper.writeValueAsString(response);
                    var rawHash = LiturgiaDiariaMapper.sha256(rawBody);
                    var result = liturgyService.importBatch(mapper.map(date, response, fetchedAt, url, rawHash));
                    created += result.created();
                    updated += result.updated();
                    snapshots.save(new RawLiturgySnapshot(
                            null, date, fetchedAt, url, rawHash, rawBody,
                            fetchedAt.plus(Duration.ofDays(sync.retentionDays()))));
                } catch (LiturgyDayNotFoundException e) {
                    skipped++;
                    log.info("liturgy sync: no liturgy published for {}", date);
                } catch (RuntimeException e) {
                    failed++;
                    meterRegistry.counter("liturgy_sync_failures_total", "date", date.toString()).increment();
                    log.warn("liturgy sync: failed for {}", date, e);
                }
            }

            if (failed == 0) {
                state.markSuccess(Instant.now(clock));
                meterRegistry.gauge("liturgy_sync_last_success_epoch_seconds", state.lastSuccessEpochSeconds());
            }
            log.info("liturgy sync: window={}..{} created={} updated={} skipped={} failed={}",
                    from, to, created, updated, skipped, failed);
            return new SyncSummary(from, to, created, updated, skipped, failed, false);
        } finally {
            running.set(false);
        }
    }

    private String urlFor(LocalDate date) {
        return sync.baseUrl() + "/v3/?dia=" + String.format(Locale.ROOT, "%02d", date.getDayOfMonth())
                + "&mes=" + String.format(Locale.ROOT, "%02d", date.getMonthValue())
                + "&ano=" + String.format(Locale.ROOT, "%04d", date.getYear());
    }

    public record SyncSummary(LocalDate from, LocalDate to, int created, int updated,
                              int skipped, int failed, boolean alreadyRunning) {
        public static SyncSummary skippedRun() {
            return new SyncSummary(null, null, 0, 0, 0, 0, true);
        }
    }
}
