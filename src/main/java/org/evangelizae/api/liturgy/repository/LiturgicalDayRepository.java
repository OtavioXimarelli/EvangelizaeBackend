package org.evangelizae.api.liturgy.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface LiturgicalDayRepository {

    Optional<LiturgicalDayDocument> findByDate(LocalDate date);

    List<LiturgicalDayDocument> findByDateBetweenOrderByDateAsc(LocalDate from, LocalDate to);

    LiturgicalDayDocument save(LiturgicalDayDocument document);
}
