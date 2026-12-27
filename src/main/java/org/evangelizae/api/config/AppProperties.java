package org.evangelizae.api.config;

import java.time.Duration;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        @Valid @NotNull Cors cors,
        @Valid @NotNull Liturgy liturgy
) {
    public record Cors(@NotEmpty List<@NotBlank String> allowedOrigins) {
    }

    public record Liturgy(@Valid @NotNull Sync sync) {

        public record Sync(
                boolean enabled,
                @NotBlank String baseUrl,
                @NotBlank String cron,
                @Min(0) int windowBeforeDays,
                @Min(0) int windowAfterDays,
                @NotNull Duration connectTimeout,
                @NotNull Duration readTimeout,
                @NotNull String providerName,
                @Min(1) int retentionDays
        ) {
        }
    }


}
