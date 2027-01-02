package com.guet.netplanllm.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "netplan")
public record NetplanProperties(@Min(1) int maxRounds,
                                @Min(1) long sseTimeoutMs,
                                @Min(1) @Max(5) int maxSubnets,
                                @NotBlank String promptDir,
                                @Valid LlmProperties llm,
                                @Valid SimulationProperties simulation) {

    public record LlmProperties(@Min(0) int maxRetries) {
    }

    public record SimulationProperties(long randomSeed,
                                       @Min(1) long maxSimTimeMs,
                                       @Min(1) int maxFailureDetails) {
    }
}