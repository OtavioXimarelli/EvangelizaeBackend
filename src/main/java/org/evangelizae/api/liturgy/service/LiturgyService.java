package org.evangelizae.api.liturgy.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.zone.ZoneRulesException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.evangelizae.api.liturgy.model.DailyLiturgy;
import org.evangelizae.api.liturgy.model.LiturgicalColor;
import org.evangelizae.api.liturgy.model.LiturgyAntiphons;
import org.evangelizae.api.liturgy.model.LiturgyGroup;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Antiphons;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.LiturgicalDay;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Prayers;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Period;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Reading;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.ReadingType;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Source;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.SourceName;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.SourceRole;
import org.evangelizae.api.liturgy.model.LiturgyImportResponse;
import org.evangelizae.api.liturgy.model.LiturgyPrayers;

import org.evangelizae.api.liturgy.model.LiturgyReading;
import org.evangelizae.api.liturgy.model.LiturgyReflection;
import org.evangelizae.api.liturgy.model.LiturgySource;
import org.evangelizae.api.liturgy.model.LiturgyWeek;
import org.evangelizae.api.liturgy.model.ReadingKind;
import org.evangelizae.api.liturgy.repository.LiturgicalDayDocument;
import org.evangelizae.api.liturgy.repository.LiturgicalDayRepository;
import org.evangelizae.api.reflection.repository.DailyReflectionRepository;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class LiturgyService {

    // --- Constants ---------------------------------------------------------

    public static final String SUPPORTED_LOCALE = "pt-BR";
    public static final String SUPPORTED_SCHEMA_VERSION = "1.0";
    public static final int WEEK_DAY_COUNT = 7;

    private static final Pattern HASH_PATTERN = Pattern.compile("^sha256:[0-9a-f]{64}$");

    // --- Dependencies ------------------------------------------------------

    private final LiturgicalDayRepository repository;
    private final DailyReflectionRepository reflectionRepository;
    private final Clock clock;

    public LiturgyService(LiturgicalDayRepository repository,
                          DailyReflectionRepository reflectionRepository, Clock clock) {
        this.repository = repository;
        this.reflectionRepository = reflectionRepository;
        this.clock = clock;
    }

    // --- Public read path --------------------------------------------------

    public DailyLiturgy getToday(String timezone, String locale) {
        var zone = parseZone(timezone);
        validateLocale(locale);
        var date = LocalDate.ofInstant(clock.instant(), zone);

        return repository.findByDate(date)
                .map(this::toDailyLiturgy)
                .orElseThrow(() -> new LiturgyUnavailableException(
                        "Liturgy is not available for " + date));
    }

    public LiturgyWeek getWeek(String timezone, String locale) {
        var zone = parseZone(timezone);
        validateLocale(locale);
        var from = LocalDate.ofInstant(clock.instant(), zone);
        var to = from.plusDays(WEEK_DAY_COUNT - 1L);

        var documents = repository.findByDateBetweenOrderByDateAsc(from, to);
        Map<LocalDate, LiturgicalDayDocument> documentsByDate = new HashMap<>();
        for (var document : documents) {
            documentsByDate.putIfAbsent(document.date(), document);
        }

        var days = new ArrayList<DailyLiturgy>(WEEK_DAY_COUNT);
        for (var date = from; !date.isAfter(to); date = date.plusDays(1)) {
            var document = documentsByDate.get(date);
            if (document == null) {
                throw new LiturgyUnavailableException("Liturgy is not available for " + date);
            }
            days.add(toDailyLiturgy(document));
        }

        return new LiturgyWeek(from, to, List.copyOf(days));
    }

    private DailyLiturgy toDailyLiturgy(LiturgicalDayDocument document) {
        var readings = document.readings();
        if (readings == null || readings.isEmpty()) {
            throw new LiturgyUnavailableException(
                    "Liturgy has no readings for " + document.date());
        }

        var groups = Arrays.stream(ReadingKind.values())
                .map(kind -> toGroup(kind, readings))
                .filter(Objects::nonNull)
                .toList();
        if (groups.isEmpty()) {
            throw new LiturgyUnavailableException(
                    "Liturgy has no reading groups for " + document.date());
        }

        var fetchedAt = document.fetchedAt() != null ? document.fetchedAt() : document.updatedAt();
        if (fetchedAt == null) {
            fetchedAt = document.createdAt();
        }
        if (fetchedAt == null) {
            throw new LiturgyUnavailableException(
                    "Liturgy has no update timestamp for " + document.date());
        }

        // A document whose source is unknown must not be served. Only providers
        // the import schema knows are provenance; a legacy storage label such as
        // "mongodb" is not, and 503 is the honest answer.
        if (!isServableProvider(document.provider())) {
            throw new LiturgyUnavailableException(
                    "Liturgy for " + document.date() + " does not declare its source");
        }

        var reflection = reflectionRepository.findByDate(document.date())
                .map(r -> new LiturgyReflection(r.text(), r.attribution(), r.reference()))
                .orElse(null);

        var prayers = document.prayers() == null
                ? new LiturgyPrayers(null, null, null)
                : new LiturgyPrayers(
                        document.prayers().collect(),
                        document.prayers().offerings(),
                        document.prayers().communion());
        var antiphons = document.antiphons() == null
                ? null
                : new LiturgyAntiphons(document.antiphons().entrance(), document.antiphons().communion());

        return new DailyLiturgy(
                document.date(),
                document.title(),
                LiturgicalColor.valueOf(document.color()),
                prayers,
                groups,
                new LiturgySource(
                        document.provider(),
                        fetchedAt,
                        LiturgySource.Freshness.LIVE),
                reflection,
                antiphons
        );
    }

    private LiturgyGroup toGroup(ReadingKind kind, List<LiturgicalDayDocument.Reading> readings) {
        var items = readings.stream()
                .filter(reading -> kind.name().equals(reading.kind()))
                .map(reading -> new LiturgyReading(
                        reading.title(), reading.reference(), reading.text(), reading.refrain()))
                .toList();
        return items.isEmpty() ? null : new LiturgyGroup(kind, items);
    }

    private static boolean isServableProvider(String provider) {
        return provider != null && Arrays.stream(SourceName.values())
                .anyMatch(name -> name.name().equals(provider));
    }

    private ZoneId parseZone(String timeZone) {
        if (!StringUtils.hasText(timeZone)) {
            throw new InvalidLiturgyRequestException("timezone is required");
        }
        try {
            return ZoneId.of(timeZone);
        } catch (ZoneRulesException exception) {
            throw new InvalidLiturgyRequestException("timezone must be a valid IANA timezone", exception);
        }
    }

    private void validateLocale(String locale) {
        if (!SUPPORTED_LOCALE.equals(locale)) {
            throw new InvalidLiturgyRequestException("locale must be pt-BR");
        }
    }

    // --- Import path -------------------------------------------------------

    public LiturgyImportResponse importBatch(LiturgyImportRequest request) {
        validateImport(request);

        var created = 0;
        var updated = 0;
        for (var day : request.days()) {
            var existingDocument = repository.findByDate(day.date());
            repository.save(toDocument(request, day, existingDocument));
            if (existingDocument.isPresent()) {
                updated++;
            } else {
                created++;
            }
        }

        return new LiturgyImportResponse(
                UUID.randomUUID(),
                LiturgyImportResponse.Status.SUCCESS,
                request.days().size(),
                created + updated,
                created,
                updated,
                0,
                List.of()
        );
    }

    private void validateImport(LiturgyImportRequest request) {
        if (request.days() == null || request.days().isEmpty()) {
            throw new InvalidLiturgyImportException("At least one liturgy day is required");
        }
        if (!SUPPORTED_SCHEMA_VERSION.equals(request.schemaVersion())) {
            throw new InvalidLiturgyImportException("Unsupported schema version: " + request.schemaVersion());
        }
        validatePeriod(request.period());

        var seenDates = new HashSet<LocalDate>();
        for (var day : request.days()) {
            validateDay(day, request.period(), seenDates);
        }
    }

    private void validateDay(LiturgicalDay day, Period period, Set<LocalDate> seenDates) {
        if (!seenDates.add(day.date())) {
            throw new InvalidLiturgyImportException("Duplicate liturgy date: " + day.date());
        }
        if (day.date().isBefore(period.from()) || day.date().isAfter(period.to())) {
            throw new InvalidLiturgyImportException(
                    "Liturgy date is outside the requested period: " + day.date());
        }

        validateContentHash(primarySource(day), day.date());
        normalizeReadings(day);
    }

    private void validatePeriod(Period period) {
        if (period.from().isAfter(period.to())) {
            throw new InvalidLiturgyImportException("Import period start must not be after its end");
        }
    }

    private void validateContentHash(Source source, LocalDate date) {
        if (!StringUtils.hasText(source.contentHash())) {
            throw new InvalidLiturgyImportException(
                    "Primary source contentHash is required for " + date);
        }
        if (!HASH_PATTERN.matcher(source.contentHash()).matches()) {
            throw new InvalidLiturgyImportException(
                    "Primary source contentHash is invalid for " + date);
        }
    }

    private Source primarySource(LiturgicalDay day) {
        var primarySources = day.sources().stream()
                .filter(source -> source.role() == SourceRole.PRIMARY)
                .toList();
        if (primarySources.size() != 1) {
            throw new InvalidLiturgyImportException(
                    "Exactly one primary source is required for " + day.date());
        }
        return primarySources.getFirst();
    }

    // --- Import to stored document -----------------------------------------

    private LiturgicalDayDocument toDocument(
            LiturgyImportRequest request,
            LiturgicalDay day,
            Optional<LiturgicalDayDocument> existing
    ) {
        var primarySource = primarySource(day);
        var now = Instant.now(clock);
        return new LiturgicalDayDocument(
                day.date().toString(),
                day.date(),
                day.celebration().name(),
                day.celebration().liturgicalColor().name(),
                normalizeReadings(day),
                day.celebration().type().name(),
                day.liturgicalSeason() == null ? null
                        : new LiturgicalDayDocument.Season(
                        day.liturgicalSeason().name(),
                        day.liturgicalSeason().week(),
                        day.liturgicalSeason().liturgicalYear()),
                day.note(),
                day.sources().stream().map(this::toDocument).toList(),
                new LiturgicalDayDocument.Validation(
                        day.validation().status().name(),
                        day.validation().sourcesCompared(),
                        List.copyOf(day.validation().warnings())),
                request.scrapedAt(),
                primarySource.contentHash(),
                primarySource.name().name(),
                primarySource.collectedAt(),
                existing.map(LiturgicalDayDocument::createdAt).orElse(now),
                now,
                now,
                day.prayers() == null ? null
                        : new Prayers(day.prayers().collect(), day.prayers().offerings(), day.prayers().communion()),
                day.antiphons() == null ? null
                        : new Antiphons(day.antiphons().entrance(), day.antiphons().communion())
        );
    }

    private LiturgicalDayDocument.Source toDocument(Source source) {
        return new LiturgicalDayDocument.Source(
                source.name().name(),
                source.role().name(),
                source.url(),
                source.collectedAt(),
                source.sourceHash(),
                source.contentHash()
        );
    }

    // --- Reading normalization ---------------------------------------------

    private List<LiturgicalDayDocument.Reading> normalizeReadings(LiturgicalDay day) {
        var readings = new ArrayList<LiturgicalDayDocument.Reading>();
        for (var reading : day.parts().readings()) {
            if (reading.options() != null && !reading.options().isEmpty()) {
                if (StringUtils.hasText(reading.text())) {
                    throw new InvalidLiturgyImportException(
                            "A reading cannot contain both text and options for " + day.date());
                }
                var kind = publicKind(reading.type());
                for (var option : reading.options()) {
                    readings.add(toReading(kind, option, reading, day.date()));
                }
                continue;
            }
            readings.add(toReading(publicKind(reading.type()), reading, null, day.date()));
        }
        if (readings.isEmpty()) {
            throw new InvalidLiturgyImportException("No readings available for " + day.date());
        }
        return List.copyOf(readings);
    }

    private LiturgicalDayDocument.Reading toReading(
            ReadingKind kind,
            Reading reading,
            Reading parentReading,
            LocalDate date
    ) {
        if (!StringUtils.hasText(reading.text())) {
            throw new InvalidLiturgyImportException("Reading text is required for " + date);
        }
        if (reading.options() != null) {
            throw new InvalidLiturgyImportException("Nested reading options are not supported for " + date);
        }
        return new LiturgicalDayDocument.Reading(
                kind.name(),
                firstText(reading.title(), reading.reference(),
                        parentReading == null ? null : parentReading.title(),
                        reading.type().name()),
                reading.reference(),
                reading.text(),
                reading.response()
        );
    }

    private ReadingKind publicKind(ReadingType type) {
        return switch (type) {
            case ACCLAMATION, SEQUENCE -> ReadingKind.EXTRA;
            default -> ReadingKind.valueOf(type.name());
        };
    }

    private String firstText(String... values) {
        return Arrays.stream(values)
                .filter(StringUtils::hasText)
                .findFirst()
                .map(String::trim)
                .orElseThrow(() -> new InvalidLiturgyImportException("Reading title is required"));
    }
}
