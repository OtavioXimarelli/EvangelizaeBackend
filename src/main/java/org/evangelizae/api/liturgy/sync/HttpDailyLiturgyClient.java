package org.evangelizae.api.liturgy.sync;

import java.time.LocalDate;
import java.util.Locale;

import org.evangelizae.api.config.AppProperties;
import org.evangelizae.api.liturgy.service.LiturgyDayNotFoundException;
import org.evangelizae.api.liturgy.service.LiturgyUpstreamException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
public class HttpDailyLiturgyClient implements DailyLiturgyClient {

    private final RestClient restClient;

    @Autowired
    public HttpDailyLiturgyClient(AppProperties properties) {
        var sync = properties.liturgy().sync();
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(sync.connectTimeout());
        factory.setReadTimeout(sync.readTimeout());
        this.restClient = RestClient.builder()
                .baseUrl(sync.baseUrl())
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    /** Test seam: a RestClient bound to a mock server. */
    HttpDailyLiturgyClient(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public SyncDayResponse fetchDay(LocalDate date) {
        try {
            var response = restClient.get()
                    .uri(uri -> uri.path("/v3/")
                            .queryParam("dia", String.format(Locale.ROOT, "%02d", date.getDayOfMonth()))
                            .queryParam("mes", String.format(Locale.ROOT, "%02d", date.getMonthValue()))
                            .queryParam("ano", String.format(Locale.ROOT, "%04d", date.getYear()))
                            .build())
                    .retrieve()
                    .body(SyncDayResponse.class);
            if (response == null) {
                throw new LiturgyUpstreamException("Empty upstream body for " + date, null);
            }
            return response;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                throw new LiturgyDayNotFoundException(date, e);
            }
            throw new LiturgyUpstreamException("Upstream status " + e.getStatusCode().value() + " for " + date, e);
        } catch (RestClientException e) {
            throw new LiturgyUpstreamException("Upstream unreachable for " + date, e);
        }
    }
}
