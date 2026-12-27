package org.evangelizae.api.liturgy.sync;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.evangelizae.api.config.AppProperties;
import org.evangelizae.api.liturgy.model.LiturgicalColor;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Antiphons;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Celebration;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.CelebrationType;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.LiturgicalDay;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Parts;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Period;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Prayers;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Reading;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.ReadingType;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Source;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.SourceName;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.SourceRole;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.Validation;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.ValidationStatus;
import org.evangelizae.api.liturgy.service.LiturgyService;
import org.evangelizae.api.liturgy.service.LiturgyUpstreamException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.util.CollectionUtils;

import tools.jackson.databind.ObjectMapper;

/** Pure v3-response → single-day {@link LiturgyImportRequest} mapping. Unknown shapes fail loudly. */
@Component
public class LiturgiaDiariaMapper {

    private static final DateTimeFormatter BR_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final ObjectMapper objectMapper;
    private final String providerName;

    public LiturgiaDiariaMapper(ObjectMapper objectMapper, AppProperties properties) {
        this.objectMapper = objectMapper;
        this.providerName = properties.liturgy().sync().providerName();
    }

    public LiturgyImportRequest map(
            LocalDate date, SyncDayResponse response, Instant fetchedAt, String url, String rawHash) {
        verifyResponseDate(date, response);
        var celebration = principalCelebration(response, date);

        var readings = new ArrayList<Reading>();
        var leituras = celebration.leituras() == null ? List.<SyncDayResponse.Leitura>of() : celebration.leituras();
        leituras.stream()
                .sorted(Comparator.comparingInt(SyncDayResponse.Leitura::ordem))
                .forEach(leitura -> readings.add(toReading(leitura, date)));

        var extras = celebration.oracoes() == null || celebration.oracoes().extras() == null
                ? List.<SyncDayResponse.Extra>of() : celebration.oracoes().extras();
        for (var extra : extras) {
            readings.add(new Reading(
                    ReadingType.SEQUENCE, null, extra.titulo(), null, requireText(extra.texto(), date), null));
        }
        if (readings.isEmpty()) {
            throw new LiturgyUpstreamException("No readings for " + date, null);
        }

        SourceName provider;
        try {
            provider = SourceName.valueOf(providerName);
        } catch (IllegalArgumentException e) {
            throw new LiturgyUpstreamException("Unknown configured provider '" + providerName + "'", e);
        }
        String celebrationHash;
        try {
            celebrationHash = sha256(objectMapper.writeValueAsString(celebration));
        } catch (RuntimeException e) {
            throw new LiturgyUpstreamException("Cannot hash celebration for " + date, e);
        }

        var day = new LiturgicalDay(
                date,
                new Celebration(
                        requireText(celebration.liturgia(), date),
                        typeOf(celebration.liturgia()),
                        colorOf(celebration.cor(), date)),
                null, // season resolver not shipped; field is optional, never guessed
                new Parts(readings),
                List.of(new Source(provider, SourceRole.PRIMARY, url, fetchedAt, celebrationHash, rawHash)),
                new Validation(ValidationStatus.VALID, 0, List.of()),
                celebration.id(),
                prayers(celebration.oracoes()),
                antiphons(celebration.antifonas()));

        return new LiturgyImportRequest(
                LiturgyService.SUPPORTED_SCHEMA_VERSION, fetchedAt, new Period(date, date), List.of(day));
    }

    private void verifyResponseDate(LocalDate date, SyncDayResponse response) {
        if (response == null || CollectionUtils.isEmpty(response.celebracoes())) {
            throw new LiturgyUpstreamException("No celebration for " + date, null);
        }
        if (StringUtils.hasText(response.data())) {
            LocalDate returned;
            try {
                returned = LocalDate.parse(response.data(), BR_DATE);
            } catch (RuntimeException e) {
                throw new LiturgyUpstreamException("Unparseable upstream date '" + response.data() + "'", e);
            }
            if (!returned.equals(date)) {
                throw new LiturgyUpstreamException("Upstream returned " + response.data() + " for " + date, null);
            }
        }
    }

    private SyncDayResponse.Celebracao principalCelebration(SyncDayResponse response, LocalDate date) {
        return response.celebracoes().stream()
                .filter(SyncDayResponse.Celebracao::principal)
                .findFirst()
                .or(() -> response.celebracoes().stream().findFirst())
                .orElseThrow(() -> new LiturgyUpstreamException("No celebration for " + date, null));
    }

    private Reading toReading(SyncDayResponse.Leitura leitura, LocalDate date) {
        var type = switch (leitura.tipo() == null ? "" : leitura.tipo().trim()) {
            case "leitura" -> leituraType(leitura);
            case "salmo" -> ReadingType.PSALM;
            case "evangelho" -> ReadingType.GOSPEL;
            case "aclamacao" -> ReadingType.ACCLAMATION;
            case "extra" -> ReadingType.SEQUENCE;
            default -> throw new LiturgyUpstreamException(
                    "Unknown reading tipo '" + leitura.tipo() + "' for " + date, null);
        };
        if (CollectionUtils.isEmpty(leitura.opcoes())) {
            throw new LiturgyUpstreamException("Reading without opcoes for " + date, null);
        }
        var options = leitura.opcoes().stream()
                .map(option -> new Reading(
                        type, option.referencia(), option.titulo(), option.refrao(),
                        requireText(option.texto(), date), null))
                .toList();
        return new Reading(type, null, leitura.rotulo(), null, null, options);
    }

    private ReadingType leituraType(SyncDayResponse.Leitura leitura) {
        var rotulo = leitura.rotulo() == null ? "" : leitura.rotulo().toLowerCase(Locale.ROOT);
        return rotulo.contains("segunda") || rotulo.contains("2ª") || rotulo.contains("2a")
                ? ReadingType.SECOND_READING : ReadingType.FIRST_READING;
    }

    private Prayers prayers(SyncDayResponse.Oracoes oracoes) {
        return oracoes == null ? null
                : new Prayers(oracoes.coleta(), oracoes.oferendas(), oracoes.comunhao());
    }

    private Antiphons antiphons(SyncDayResponse.Antifonas antifonas) {
        return antifonas == null ? null
                : new Antiphons(antifonas.entrada(), antifonas.comunhao());
    }

    private LiturgicalColor colorOf(String cor, LocalDate date) {
        return switch (cor == null ? "" : cor.trim().toLowerCase(Locale.ROOT)) {
            case "verde" -> LiturgicalColor.GREEN;
            case "vermelho" -> LiturgicalColor.RED;
            case "roxo" -> LiturgicalColor.PURPLE;
            case "rosa" -> LiturgicalColor.ROSE;
            case "branco" -> LiturgicalColor.WHITE;
            default -> throw new LiturgyUpstreamException(
                    "Unknown liturgical color '" + cor + "' for " + date, null);
        };
    }

    private CelebrationType typeOf(String liturgia) {
        var text = liturgia == null ? "" : liturgia.toLowerCase(Locale.ROOT);
        if (text.contains("solenidade")) {
            return CelebrationType.SOLEMNITY;
        }
        if (text.contains("festa")) {
            return CelebrationType.FEAST;
        }
        if (text.contains("memória") || text.contains("memoria")) {
            return CelebrationType.MEMORIAL;
        }
        if (text.contains("domingo") || text.contains("vigília") || text.contains("vigilia")) {
            return CelebrationType.SUNDAY;
        }
        return CelebrationType.WEEKDAY;
    }

    private String requireText(String value, LocalDate date) {
        if (!StringUtils.hasText(value)) {
            throw new LiturgyUpstreamException("Missing upstream text for " + date, null);
        }
        return value;
    }

    static String sha256(String value) {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "sha256:" + java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
