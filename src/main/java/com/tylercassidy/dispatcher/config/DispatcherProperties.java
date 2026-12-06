package com.tylercassidy.dispatcher.config;

import java.time.Duration;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("dispatcher")
public record DispatcherProperties(
	boolean workerEnabled,
	@NotNull Duration pollInterval,
	@Min(1) @Max(1000) int batchSize,
	@Min(1) int maxAttempts,
	@NotNull Duration initialRetryDelay,
	@Min(1) int backoffMultiplier,
	@NotNull Duration maxRetryDelay,
	@NotNull Duration processingTimeout,
	@NotNull Duration providerLatency) {

	public DispatcherProperties {
		if (pollInterval != null && pollInterval.compareTo(Duration.ofMillis(1)) < 0) {
			throw new IllegalArgumentException("Poll interval must be at least 1ms");
		}
		if ((initialRetryDelay != null && initialRetryDelay.isNegative())
			|| (maxRetryDelay != null && maxRetryDelay.isNegative())
			|| (providerLatency != null && providerLatency.isNegative())) {
			throw new IllegalArgumentException("Retry delays and provider latency must be nonnegative");
		}
		if (processingTimeout != null && providerLatency != null && processingTimeout.compareTo(providerLatency) <= 0) {
			throw new IllegalArgumentException("Processing timeout must exceed provider latency");
		}
	}
}
