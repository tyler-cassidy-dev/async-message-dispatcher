package com.tylercassidy.dispatcher.worker;

import com.tylercassidy.dispatcher.config.DispatcherProperties;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RetryPolicy {
	private final DispatcherProperties properties;

	public Duration delayAfter(int attempt) {
		Duration delay = properties.initialRetryDelay();
		Duration cap = properties.maxRetryDelay();
		int multiplier = properties.backoffMultiplier();
		if (delay.compareTo(cap) >= 0) {
			return cap;
		}
		if (delay.isZero() || multiplier == 1) {
			return delay;
		}
		Duration threshold = cap.dividedBy(multiplier);
		for (int i = 1; i < attempt; i++) {
			if (delay.compareTo(threshold) > 0) {
				return cap;
			}
			delay = delay.multipliedBy(multiplier);
		}
		return delay;
	}
}
