package org.evangelizae.api.liturgy.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.evangelizae.api.liturgy.model.DailyLiturgy;
import org.evangelizae.api.liturgy.model.LiturgicalColor;
import org.evangelizae.api.liturgy.model.LiturgyGroup;
import org.evangelizae.api.liturgy.model.LiturgyPrayers;
import org.evangelizae.api.liturgy.model.LiturgyReading;
import org.evangelizae.api.liturgy.model.LiturgySource;
import org.evangelizae.api.liturgy.model.LiturgyWeek;
import org.evangelizae.api.liturgy.model.ReadingKind;
import org.evangelizae.api.liturgy.service.InvalidLiturgyRequestException;
import org.evangelizae.api.liturgy.service.LiturgyService;
import org.evangelizae.api.liturgy.service.LiturgyUnavailableException;
import org.evangelizae.api.web.HealthController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {LiturgyController.class, HealthController.class})
class LiturgyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LiturgyService liturgyService;

    @MockitoBean
    private Clock clock;

    @BeforeEach
    void setUpClock() {
        when(clock.instant()).thenReturn(Instant.parse("2026-09-24T02:00:00Z"));
    }

    @Test
    void returnsServiceUnavailableWhenLiturgyIsMissing() throws Exception {
        when(liturgyService.getToday("America/Sao_Paulo", "pt-BR"))
                .thenThrow(new LiturgyUnavailableException(
                        "A liturgia não está disponível para o dia de 2026-09-24"));

        mockMvc.perform(get("/api/v1/liturgy/today")
                        .header("X-Timezone", "America/Sao_Paulo")
                        .header("Accept-Language", "pt-BR"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("LITURGY_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value(
                        "A liturgia não está disponível para o dia de 2026-09-24"))
                .andExpect(jsonPath("$.path").value("/api/v1/liturgy/today"));
    }

    @Test
    void returnsTheSevenDayLiturgyWindow() throws Exception {
        var from = LocalDate.parse("2026-09-23");
        var to = LocalDate.parse("2026-09-29");
        var days = from.datesUntil(to.plusDays(1))
                .map(LiturgyControllerTest::dailyLiturgy)
                .toList();
        when(liturgyService.getWeek("America/Sao_Paulo", "pt-BR"))
                .thenReturn(new LiturgyWeek(from, to, days));

        mockMvc.perform(get("/api/v1/liturgy/week")
                        .header("X-Timezone", "America/Sao_Paulo")
                        .header("Accept-Language", "pt-BR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2026-09-23"))
                .andExpect(jsonPath("$.to").value("2026-09-29"))
                .andExpect(jsonPath("$.days.length()").value(7))
                .andExpect(jsonPath("$.days[0].date").value("2026-09-23"))
                .andExpect(jsonPath("$.days[6].date").value("2026-09-29"));
    }

    @Test
    void weekReturnsUnavailableWhenAnyDayIsMissing() throws Exception {
        when(liturgyService.getWeek("America/Sao_Paulo", "pt-BR"))
                .thenThrow(new LiturgyUnavailableException(
                        "A liturgia não está disponível para o dia de 2026-09-25"));

        mockMvc.perform(get("/api/v1/liturgy/week")
                        .header("X-Timezone", "America/Sao_Paulo")
                        .header("Accept-Language", "pt-BR"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("LITURGY_UNAVAILABLE"))
                .andExpect(jsonPath("$.path").value("/api/v1/liturgy/week"));
    }

    @Test
    void validatesTheLocale() throws Exception {
        when(liturgyService.getToday("America/Sao_Paulo", "en-US"))
                .thenThrow(new InvalidLiturgyRequestException("locale must be pt-BR"));

        mockMvc.perform(get("/api/v1/liturgy/today")
                        .header("X-Timezone", "America/Sao_Paulo")
                        .header("Accept-Language", "en-US"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void returnsServiceUnavailableWhenStorageIsUnreachable() throws Exception {
        when(liturgyService.getToday("America/Sao_Paulo", "pt-BR"))
                .thenThrow(new DataAccessResourceFailureException("Timed out connecting to mongo:27017"));

        mockMvc.perform(get("/api/v1/liturgy/today")
                        .header("X-Timezone", "America/Sao_Paulo")
                        .header("Accept-Language", "pt-BR"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("STORAGE_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("Storage is temporarily unavailable"));
    }

    @Test
    void fallsBackToDeprecatedQueryParamsAndHeadersTakePrecedence() throws Exception {
        when(liturgyService.getToday("America/Sao_Paulo", "pt-BR"))
                .thenThrow(new LiturgyUnavailableException("unavailable"));

        // Deprecated query fallback still works.
        mockMvc.perform(get("/api/v1/liturgy/today")
                        .queryParam("timezone", "America/Sao_Paulo")
                        .queryParam("locale", "pt-BR"))
                .andExpect(status().isServiceUnavailable());

        // Headers win over conflicting query params; first Accept-Language tag is used.
        mockMvc.perform(get("/api/v1/liturgy/today")
                        .header("X-Timezone", "America/Sao_Paulo")
                        .header("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
                        .queryParam("timezone", "Europe/London")
                        .queryParam("locale", "en-US"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void rejectsMissingTimezoneAndLocaleHeaders() throws Exception {
        when(liturgyService.getToday(null, null))
                .thenThrow(new InvalidLiturgyRequestException("timezone is required"));

        mockMvc.perform(get("/api/v1/liturgy/today"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void healthEndpointReturnsUp() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void actuatorIsNotExposedUnderApiPrefix() throws Exception {
        mockMvc.perform(get("/api/v1/actuator/health"))
                .andExpect(status().isNotFound());
    }

    @Test
    void omitsReflectionWhenAbsent() throws Exception {
        when(liturgyService.getToday("America/Sao_Paulo", "pt-BR")).thenReturn(new DailyLiturgy(
                LocalDate.parse("2026-09-24"),
                "Quarta-feira",
                LiturgicalColor.GREEN,
                new LiturgyPrayers(null, null, null),
                List.of(new LiturgyGroup(ReadingKind.GOSPEL,
                        List.of(new LiturgyReading("Evangelho", "Mt 11,11-15", "Texto", null)))),
                new LiturgySource("CNBB", Instant.parse("2026-09-24T01:00:00Z"), LiturgySource.Freshness.LIVE),
                null,
                null
        ));

        mockMvc.perform(get("/api/v1/liturgy/today")
                        .header("X-Timezone", "America/Sao_Paulo")
                        .header("Accept-Language", "pt-BR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reflection").doesNotExist());
    }

    private static DailyLiturgy dailyLiturgy(LocalDate date) {
        return new DailyLiturgy(
                date,
                "Quarta-feira",
                LiturgicalColor.GREEN,
                new LiturgyPrayers(null, null, null),
                List.of(new LiturgyGroup(ReadingKind.GOSPEL,
                        List.of(new LiturgyReading("Evangelho", "Mt 11,11-15", "Texto", null)))),
                new LiturgySource(
                        "LITURGIA_DIARIA",
                        Instant.parse("2026-09-24T01:00:00Z"),
                        LiturgySource.Freshness.LIVE),
                null,
                null
        );
    }
}

