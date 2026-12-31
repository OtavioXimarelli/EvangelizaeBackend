package org.evangelizae.api.liturgy.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.evangelizae.api.config.AppProperties;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest;
import org.evangelizae.api.liturgy.model.LiturgyImportResponse;
import org.evangelizae.api.liturgy.service.LiturgyDayNotFoundException;
import org.evangelizae.api.liturgy.service.LiturgyService;
import org.evangelizae.api.liturgy.service.LiturgyUpstreamException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class LiturgySyncServiceTest {

    @Mock DailyLiturgyClient client;
    @Mock LiturgiaDiariaMapper mapper;
    @Mock LiturgyService liturgyService;
    @Mock RawLiturgySnapshotRepository snapshots;

    private final MeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-17T11:00:00Z"), ZoneOffset.UTC);

    private LiturgySyncService service() {
        return new LiturgySyncService(client, mapper, liturgyService, snapshots,
                new ObjectMapper(), clock, properties(), new SyncState(), meterRegistry);
    }

    private static AppProperties properties() {
        return new AppProperties(
                new AppProperties.Cors(List.of("http://localhost:3000")),
                new AppProperties.Liturgy(
                        new AppProperties.Liturgy.Sync(
                                true, "https://upstream.example.test", "0 10 5 * * *", 0, 6,
                                Duration.ofSeconds(2), Duration.ofSeconds(10), "LITURGIA_DIARIA", 90)));
    }

    private SyncDayResponse okResponse() {
        return new ObjectMapper().readValue(
                "{\"data\":\"17/12/2026\",\"celebracoes\":[]}", SyncDayResponse.class);
    }

    @Test
    void skipsMissingDaysWithoutAbortingTheWindow() {
        when(client.fetchDay(any())).thenThrow(
                new LiturgyDayNotFoundException(LocalDate.parse("2026-12-18"), null));

        var summary = service().runOnce();

        assertThat(summary.from()).isEqualTo(LocalDate.parse("2026-12-17"));
        assertThat(summary.to()).isEqualTo(LocalDate.parse("2026-12-23"));
        assertThat(summary.failed()).isZero();
        assertThat(summary.skipped()).isEqualTo(7);
        verify(client, times(7)).fetchDay(any());
        verify(liturgyService, never()).importBatch(any());
    }

    @Test
    void aFailingDayDoesNotPreventOtherDaysAndNeverDeletes() {
        when(client.fetchDay(any())).thenReturn(okResponse());
        when(client.fetchDay(LocalDate.parse("2026-12-18")))
                .thenThrow(new LiturgyUpstreamException("boom", null));
        when(mapper.map(any(), any(), any(), any(), any())).thenReturn(
                new LiturgyImportRequest("1.0", Instant.now(clock),
                        new LiturgyImportRequest.Period(LocalDate.parse("2026-12-17"), LocalDate.parse("2026-12-17")),
                        List.of()));
        when(liturgyService.importBatch(any())).thenReturn(new LiturgyImportResponse(
                UUID.randomUUID(), LiturgyImportResponse.Status.SUCCESS, 1, 1, 1, 0, 0, List.of()));

        var summary = service().runOnce();

        assertThat(summary.failed()).isEqualTo(1);
        assertThat(summary.created()).isEqualTo(6);
        verify(client, times(7)).fetchDay(any());
        // No delete path exists on the snapshot repository usage: only saves.
        verify(snapshots, times(6)).save(any());
        verify(snapshots, never()).delete(any(RawLiturgySnapshot.class));
    }
}
