package org.evangelizae.api.liturgy.sync;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Upstream liturgia-diaria v3 payload; field names are the API's Portuguese names. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SyncDayResponse(String data, List<Celebracao> celebracoes) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Celebracao(
            String id,
            String liturgia,
            String cor,
            boolean principal,
            Oracoes oracoes,
            Antifonas antifonas,
            List<Leitura> leituras
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Oracoes(String coleta, String oferendas, String comunhao, List<Extra> extras) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Extra(String titulo, String texto) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Antifonas(String entrada, String comunhao) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Leitura(int ordem, String tipo, String rotulo, List<Opcao> opcoes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Opcao(String referencia, String titulo, String refrao, String texto) {
    }
}
