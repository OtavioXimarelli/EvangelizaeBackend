package org.evangelizae.api.liturgy.sync;

import java.time.Instant;
import java.time.LocalDate;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** Internal-only upstream payload copy; never embedded in liturgical_days, never served. */
@Document("liturgy_sync_raw")
public record RawLiturgySnapshot(
        @Id String id,
        LocalDate date,
        Instant fetchedAt,
        String url,
        String sha256,
        String body,
        Instant expiresAt
) {
}
