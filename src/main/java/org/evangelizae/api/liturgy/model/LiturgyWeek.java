package org.evangelizae.api.liturgy.model;

import java.time.LocalDate;
import java.util.List;

public record LiturgyWeek(
        LocalDate from,
        LocalDate to,
        List<DailyLiturgy> days
) {
}
