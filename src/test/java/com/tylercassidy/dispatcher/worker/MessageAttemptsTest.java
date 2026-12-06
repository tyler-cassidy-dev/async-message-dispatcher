package com.tylercassidy.dispatcher.worker;

import com.tylercassidy.dispatcher.config.DispatcherProperties;
import com.tylercassidy.dispatcher.delivery.DeliveryProvider.Outcome;
import com.tylercassidy.dispatcher.model.Message;
import com.tylercassidy.dispatcher.model.MessageStatus;
import com.tylercassidy.dispatcher.repository.MessageRepository;
import java.time.*;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MessageAttemptsTest {
	private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
	private final UUID id = UUID.randomUUID();
	private final MessageRepository repository = mock(MessageRepository.class);
	private final DispatcherProperties properties = new DispatcherProperties(false, Duration.ofMillis(500), 20, 3,
		Duration.ofSeconds(2), 2, Duration.ofSeconds(30), Duration.ofMinutes(1), Duration.ZERO);
	private final MessageAttempts attempts = new MessageAttempts(repository, properties, new RetryPolicy(properties),
		Clock.fixed(NOW, ZoneOffset.UTC));
	private final Message message = new Message("recipient", "body", null, NOW.minusSeconds(120));

	@BeforeEach
	void returnMessageForUpdate() {
		when(repository.findForUpdate(id)).thenReturn(Optional.of(message));
	}

	@Test
	void recordsSuccessfulDeliveryAndPreventsReclaiming() {
		var claim = attempts.claim(id).orElseThrow();
		assertThat(message.getStatus()).isEqualTo(MessageStatus.PROCESSING);
		assertThat(claim.attempt()).isEqualTo(1);

		attempts.complete(claim, Outcome.DELIVERED);

		assertThat(message.getStatus()).isEqualTo(MessageStatus.DELIVERED);
		assertThat(message.getDeliveredAt()).isEqualTo(NOW);
		assertThat(attempts.claim(id)).isEmpty();
		assertThatIllegalStateException().isThrownBy(() -> message.deliveryFailed(NOW, "Late result", null));
	}

	@Test
	void retriesTemporaryFailureAfterTheDelay() {
		attempts.complete(attempts.claim(id).orElseThrow(), Outcome.TRANSIENT_FAILURE);

		assertThat(message.getStatus()).isEqualTo(MessageStatus.RETRY_PENDING);
		assertThat(message.getLastError()).isEqualTo("Temporary delivery failure");
		assertThat(message.getNextEligibleAt()).isEqualTo(NOW.plusSeconds(2));
		assertThat(attempts.claim(id)).isEmpty();
		assertThat(message.claim(NOW.plusSeconds(2))).isTrue();
		assertThat(message.getAttemptCount()).isEqualTo(2);
	}

	@Test
	void stopsAfterTheLastAllowedAttempt() {
		for (int i = 0; i < 2; i++) {
			message.claim(NOW.minusSeconds(120));
			message.deliveryFailed(NOW.minusSeconds(120), "Temporary delivery failure", NOW.minusSeconds(120));
		}
		attempts.complete(attempts.claim(id).orElseThrow(), Outcome.TRANSIENT_FAILURE);

		assertThat(message.getAttemptCount()).isEqualTo(3);
		assertThat(message.getStatus()).isEqualTo(MessageStatus.FAILED);
		assertThat(message.getNextEligibleAt()).isNull();
	}

	@Test
	void failsImmediatelyOnPermanentFailure() {
		attempts.complete(attempts.claim(id).orElseThrow(), Outcome.PERMANENT_FAILURE);

		assertThat(message.getStatus()).isEqualTo(MessageStatus.FAILED);
		assertThat(message.getLastError()).isEqualTo("Permanent delivery failure");
		assertThat(message.getAttemptCount()).isEqualTo(1);
		assertThat(message.getNextEligibleAt()).isNull();
	}

	@Test
	void recoversOnlyStaleAttemptsAndIgnoresOldCompletion() {
		Instant lastAttempt = NOW.minusSeconds(60);
		message.claim(lastAttempt);
		attempts.recover(id, lastAttempt.minusNanos(1));
		assertThat(message.getStatus()).isEqualTo(MessageStatus.PROCESSING);
		attempts.recover(id, lastAttempt);
		assertThat(message.getStatus()).isEqualTo(MessageStatus.RETRY_PENDING);
		assertThat(message.getAttemptCount()).isEqualTo(1);
		assertThat(message.getLastError()).isEqualTo("Delivery attempt timed out");

		message.claim(NOW.plusSeconds(2));
		attempts.complete(new MessageAttempts.Claim(id, "recipient", "body", 1), Outcome.DELIVERED);
		assertThat(message.isProcessingAttempt(2)).isTrue();
	}

	@Test
	void failsAStaleMessageAtItsAttemptLimit() {
		Instant lastAttempt = NOW.minusSeconds(60);
		for (int i = 0; i < 2; i++) {
			message.claim(lastAttempt);
			message.deliveryFailed(lastAttempt, "Temporary delivery failure", lastAttempt);
		}
		message.claim(lastAttempt);
		attempts.recover(id, lastAttempt);

		assertThat(message.getStatus()).isEqualTo(MessageStatus.FAILED);
		assertThat(message.getAttemptCount()).isEqualTo(3);
		assertThat(message.getNextEligibleAt()).isNull();
	}
}
