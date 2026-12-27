package org.evangelizae.api.liturgy.sync;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Actuator-only (management port). Deliberately not wired into /api/v1/health,
 * so an upstream outage cannot restart-loop the container.
 */
@Component("liturgySync")
@ConditionalOnProperty(prefix = "app.liturgy.sync", name = "enabled", havingValue = "true")
class LiturgySyncHealthIndicator implements HealthIndicator {

    private final SyncState state;
    private final Clock clock;

    LiturgySyncHealthIndicator(SyncState state, Clock clock) {
        this.state = state;
        this.clock = clock;
    }

    @Override
    public Health health() {
        var last = state.lastSuccessAt();
        var healthy = last != null && last.isAfter(Instant.now(clock).minus(Duration.ofHours(26)));
        return (healthy ? Health.up() : Health.down())
                .withDetail("lastSuccessAt", last == null ? "never" : last.toString())
                .build();
    }
}
