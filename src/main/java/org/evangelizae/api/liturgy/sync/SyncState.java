package org.evangelizae.api.liturgy.sync;

import java.time.Instant;

import org.springframework.stereotype.Component;

@Component
class SyncState {

    private volatile Instant lastSuccessAt;

    Instant lastSuccessAt() {
        return lastSuccessAt;
    }

    void markSuccess(Instant at) {
        lastSuccessAt = at;
    }

    long lastSuccessEpochSeconds() {
        return lastSuccessAt == null ? 0L : lastSuccessAt.getEpochSecond();
    }
}
