package com.tylercassidy.dispatcher.worker;

import com.tylercassidy.dispatcher.config.DispatcherProperties;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class RetryPolicyTest {
	@Test
	void doublesTheDelayAndCapsIt() {
		var policy = policy(2, 2);
		assertThat(policy.delayAfter(1)).isEqualTo(Duration.ofSeconds(2));
		assertThat(policy.delayAfter(2)).isEqualTo(Duration.ofSeconds(4));
		assertThat(policy.delayAfter(4)).isEqualTo(Duration.ofSeconds(16));
		assertThat(policy.delayAfter(5)).isEqualTo(Duration.ofSeconds(30));
		assertThat(policy.delayAfter(Integer.MAX_VALUE)).isEqualTo(Duration.ofSeconds(30));
	}

	@Test
	void supportsFixedDelayAndCapsTheFirstRetry() {
		assertThat(policy(2, 1).delayAfter(20)).isEqualTo(Duration.ofSeconds(2));
		assertThat(policy(60, 2).delayAfter(1)).isEqualTo(Duration.ofSeconds(30));
		assertThat(policy(0, 2).delayAfter(Integer.MAX_VALUE)).isZero();
	}

	private RetryPolicy policy(int initial, int multiplier) {
		return new RetryPolicy(new DispatcherProperties(false, Duration.ofMillis(500), 20, 3,
			Duration.ofSeconds(initial), multiplier, Duration.ofSeconds(30), Duration.ofMinutes(1), Duration.ZERO));
	}
}
