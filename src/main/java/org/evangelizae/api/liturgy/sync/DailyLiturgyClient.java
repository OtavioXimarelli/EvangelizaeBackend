package org.evangelizae.api.liturgy.sync;

import java.time.LocalDate;

public interface DailyLiturgyClient {
    SyncDayResponse fetchDay(LocalDate date);
}
