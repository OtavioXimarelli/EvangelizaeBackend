package org.evangelizae.api.liturgy.sync;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Configuration
@EnableScheduling
class SchedulingConfiguration {
}

@Component
@ConditionalOnProperty(prefix = "app.liturgy.sync", name = "enabled", havingValue = "true")
class LiturgySyncScheduler {

    private final LiturgySyncService syncService;

    LiturgySyncScheduler(LiturgySyncService syncService) {
        this.syncService = syncService;
    }

    @Scheduled(cron = "${app.liturgy.sync.cron}", zone = "America/Sao_Paulo")
    void sync() {
        syncService.runOnce();
    }
}
