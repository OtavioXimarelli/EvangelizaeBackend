package org.evangelizae.api.liturgy.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.time.LocalDate;

import org.evangelizae.api.liturgy.service.LiturgyDayNotFoundException;
import org.evangelizae.api.liturgy.service.LiturgyUpstreamException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpDailyLiturgyClientTest {

    private RestClient.Builder builder() {
        return RestClient.builder().baseUrl("https://upstream.example.test");
    }

    @Test
    void maps404ToDayNotFound() {
        var builder = builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(containsString("/v3/?dia=01&mes=02&ano=2080")))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> new HttpDailyLiturgyClient(builder.build()).fetchDay(LocalDate.parse("2080-02-01")))
                .isInstanceOf(LiturgyDayNotFoundException.class);
        server.verify();
    }

    @Test
    void maps500ToUpstreamException() {
        var builder = builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(containsString("/v3/")))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> new HttpDailyLiturgyClient(builder.build()).fetchDay(LocalDate.parse("2026-12-17")))
                .isInstanceOf(LiturgyUpstreamException.class);
        server.verify();
    }

    @Test
    void parses200Body() {
        var builder = builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(containsString("/v3/")))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"data\":\"17/12/2026\",\"celebracoes\":[]}"));

        var response = new HttpDailyLiturgyClient(builder.build()).fetchDay(LocalDate.parse("2026-12-17"));

        assertThat(response.data()).isEqualTo("17/12/2026");
        assertThat(response.celebracoes()).isEmpty();
        server.verify();
    }
}
