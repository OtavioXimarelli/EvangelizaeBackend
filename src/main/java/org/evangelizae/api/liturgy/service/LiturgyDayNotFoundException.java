package org.evangelizae.api.liturgy.service;

import java.time.LocalDate;

public class LiturgyDayNotFoundException extends RuntimeException {
    public LiturgyDayNotFoundException(LocalDate date, Throwable cause) {
        super("Liturgy day not found: " + date, cause);
    }
}
