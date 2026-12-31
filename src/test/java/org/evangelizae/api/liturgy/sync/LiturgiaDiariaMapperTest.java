package org.evangelizae.api.liturgy.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.evangelizae.api.config.AppProperties;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.ReadingType;
import org.evangelizae.api.liturgy.model.LiturgyImportRequest.SourceName;
import org.evangelizae.api.liturgy.service.LiturgyUpstreamException;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

class LiturgiaDiariaMapperTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final LiturgiaDiariaMapper mapper = new LiturgiaDiariaMapper(objectMapper, properties());

    private static AppProperties properties() {
        return new AppProperties(
                new AppProperties.Cors(List.of("http://localhost:3000")),
                new AppProperties.Liturgy(
                        new AppProperties.Liturgy.Sync(
                                false, "https://liturgia.up.railway.app", "0 10 5 * * *", 0, 6,
                                Duration.ofSeconds(2), Duration.ofSeconds(10), "LITURGIA_DIARIA", 90)));
    }

    /** Structural fixture in the real v3 shape; texts are placeholders, not liturgical content. */
    private SyncDayResponse response(String json) {
        return objectMapper.readValue(json, SyncDayResponse.class);
    }

    @Test
    void picksPrincipalCelebrationAndCarriesPrayersAntiphonsAndRefrains() {
        var json = """
                {"data":"03/01/2024","celebracoes":[
                  {"id":"secondary","liturgia":"Secundaria","cor":"Verde","principal":false,
                   "oracoes":{"coleta":"x","oferendas":"x","comunhao":"x","extras":[]},
                   "antifonas":{"entrada":"x","comunhao":"x"},
                   "leituras":[{"ordem":1,"tipo":"leitura","rotulo":"Primeira Leitura",
                     "opcoes":[{"referencia":"Gn 1","titulo":"Leitura","texto":"texto"}]}]},
                  {"id":"principal-id","liturgia":"4a feira do Tempo do Natal, Solenidade","cor":"Branco","principal":true,
                   "oracoes":{"coleta":"coleta-texto","oferendas":"oferendas-texto","comunhao":"comunhao-texto",
                     "extras":[{"titulo":"Apos a leitura","texto":"extra-texto"}]},
                   "antifonas":{"entrada":"entrada-texto","comunhao":"comunhao-antifona"},
                   "leituras":[
                     {"ordem":2,"tipo":"salmo","rotulo":"Salmo Responsorial",
                      "opcoes":[{"referencia":"Sl 97","refrao":"refrao-texto","texto":"salmo-texto"}]},
                     {"ordem":1,"tipo":"leitura","rotulo":"Primeira Leitura",
                      "opcoes":[{"referencia":"1Jo 2","titulo":"Primeira Carta","texto":"leitura-texto"}]},
                     {"ordem":3,"tipo":"leitura","rotulo":"Segunda Leitura",
                      "opcoes":[{"referencia":"Rm 8","titulo":"Carta","texto":"segunda-texto"}]}
                   ]}
                ]}
                """;

        var request = mapper.map(LocalDate.parse("2024-01-03"), response(json),
                Instant.parse("2026-01-02T08:00:00Z"), "https://example.test/v3/",
                "sha256:" + "a".repeat(64));

        var day = request.days().getFirst();
        assertThat(day.celebration().name()).contains("Solenidade");
        assertThat(day.celebration().liturgicalColor().name()).isEqualTo("WHITE");
        assertThat(day.note()).isEqualTo("principal-id");
        assertThat(day.prayers().collect()).isEqualTo("coleta-texto");
        assertThat(day.prayers().offerings()).isEqualTo("oferendas-texto");
        assertThat(day.prayers().communion()).isEqualTo("comunhao-texto");
        assertThat(day.antiphons().entrance()).isEqualTo("entrada-texto");
        assertThat(day.antiphons().communion()).isEqualTo("comunhao-antifona");
        assertThat(day.sources().getFirst().name()).isEqualTo(SourceName.LITURGIA_DIARIA);
        assertThat(day.sources().getFirst().contentHash()).matches("sha256:[0-9a-f]{64}");
        assertThat(day.sources().getFirst().sourceHash()).matches("sha256:[0-9a-f]{64}");

        // Ordered by `ordem`; parent readings carry options, extras become SEQUENCE.
        assertThat(day.parts().readings()).hasSize(4);
        var first = day.parts().readings().get(0);
        assertThat(first.type()).isEqualTo(ReadingType.FIRST_READING);
        assertThat(first.options()).singleElement().satisfies(o -> assertThat(o.text()).isEqualTo("leitura-texto"));
        var psalm = day.parts().readings().get(1);
        assertThat(psalm.type()).isEqualTo(ReadingType.PSALM);
        assertThat(psalm.options().getFirst().response()).isEqualTo("refrao-texto");
        assertThat(day.parts().readings().get(2).type()).isEqualTo(ReadingType.SECOND_READING);
        var extra = day.parts().readings().get(3);
        assertThat(extra.type()).isEqualTo(ReadingType.SEQUENCE);
        assertThat(extra.text()).isEqualTo("extra-texto");
    }

    @Test
    void rejectsMismatchedDataAndUnknownColor() {
        var wrongDate = response("""
                {"data":"04/01/2024","celebracoes":[{"id":"a","liturgia":"X","cor":"Branco","principal":true,
                  "leituras":[{"ordem":1,"tipo":"leitura","rotulo":"Primeira Leitura",
                    "opcoes":[{"referencia":"Gn 1","titulo":"t","texto":"texto"}]}]}]}
                """);
        assertThatThrownBy(() -> mapper.map(LocalDate.parse("2024-01-03"), wrongDate,
                Instant.now(), "https://example.test/", "sha256:" + "a".repeat(64)))
                .isInstanceOf(LiturgyUpstreamException.class);

        var badColor = response("""
                {"data":"03/01/2024","celebracoes":[{"id":"a","liturgia":"X","cor":"Dourado","principal":true,
                  "leituras":[{"ordem":1,"tipo":"leitura","rotulo":"Primeira Leitura",
                    "opcoes":[{"referencia":"Gn 1","titulo":"t","texto":"texto"}]}]}]}
                """);
        assertThatThrownBy(() -> mapper.map(LocalDate.parse("2024-01-03"), badColor,
                Instant.now(), "https://example.test/", "sha256:" + "a".repeat(64)))
                .isInstanceOf(LiturgyUpstreamException.class);
    }
}
