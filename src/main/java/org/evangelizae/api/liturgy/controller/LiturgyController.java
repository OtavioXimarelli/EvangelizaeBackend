package org.evangelizae.api.liturgy.controller;

import org.evangelizae.api.liturgy.model.DailyLiturgy;
import org.evangelizae.api.liturgy.model.LiturgyWeek;
import org.evangelizae.api.liturgy.service.LiturgyService;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/liturgy", produces = MediaType.APPLICATION_JSON_VALUE)
public class LiturgyController {

    private final LiturgyService liturgyService;

    public LiturgyController(LiturgyService liturgyService) {
        this.liturgyService = liturgyService;
    }

    @GetMapping("/today")
    public DailyLiturgy getToday(
            @RequestHeader(value = "X-Timezone", required = false) String timezoneHeader,
            @RequestHeader(value = "Accept-Language", required = false) String acceptLanguage,
            // Deprecated fallback: headers above take precedence.
            @RequestParam(required = false) String timezone,
            @RequestParam(required = false) String locale
    ) {
        return liturgyService.getToday(
                resolveTimezone(timezoneHeader, timezone),
                resolveLocale(acceptLanguage, locale));
    }

    @GetMapping("/week")
    public LiturgyWeek getWeek(
            @RequestHeader(value = "X-Timezone", required = false) String timezoneHeader,
            @RequestHeader(value = "Accept-Language", required = false) String acceptLanguage,
            @RequestParam(required = false) String timezone,
            @RequestParam(required = false) String locale
    ) {
        return liturgyService.getWeek(
                resolveTimezone(timezoneHeader, timezone),
                resolveLocale(acceptLanguage, locale));
    }

    private static String resolveTimezone(String timezoneHeader, String timezoneQuery) {
        return StringUtils.hasText(timezoneHeader) ? timezoneHeader.trim() : timezoneQuery;
    }

    private static String resolveLocale(String acceptLanguage, String localeQuery) {
        return StringUtils.hasText(acceptLanguage) ? primaryLanguageTag(acceptLanguage) : localeQuery;
    }

    private static String primaryLanguageTag(String acceptLanguage) {
        return acceptLanguage.split(",")[0].split(";")[0].trim();
    }
}
