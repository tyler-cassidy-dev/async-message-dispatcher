package com.tylercassidy.dispatcher.worker;

import com.tylercassidy.dispatcher.config.DispatcherProperties;
import com.tylercassidy.dispatcher.delivery.DeliveryProvider.Outcome;
import com.tylercassidy.dispatcher.repository.MessageRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class MessageAttempts {
	private final MessageRepository repository;
	private final DispatcherProperties properties;
	private final RetryPolicy retryPolicy;
	private final Clock clock;

	@Transactional
	public Optional<Claim> claim(UUID id) {
		var message = repository.findForUpdate(id).orElse(null);
		if (message == null || !message.claim(clock.instant())) {
			return Optional.empty();
		}
		return Optional.of(new Claim(id, message.getRecipient(), message.getBody(), message.getAttemptCount()));
	}

	@Transactional
	public void complete(Claim claim, Outcome outcome) {
		repository.findForUpdate(claim.id()).filter(message -> message.isProcessingAttempt(claim.attempt())).ifPresent(message -> {
			Instant now = clock.instant();
			switch (outcome) {
				case DELIVERED -> {
					message.delivered(now);
					log.info("Delivered message {} on attempt {}", claim.id(), claim.attempt());
				}
				case TRANSIENT_FAILURE -> {
					Instant retryAt = retryAt(claim.attempt(), now);
					message.deliveryFailed(now, "Temporary delivery failure", retryAt);
					log.info("Temporary delivery failure for message {} on attempt {}", claim.id(), claim.attempt());
					if (retryAt != null) {
						log.info("Scheduled retry for message {} at {}", claim.id(), retryAt);
					}
				}
				case PERMANENT_FAILURE -> {
					message.deliveryFailed(now, "Permanent delivery failure", null);
					log.info("Permanent delivery failure for message {}", claim.id());
				}
			}
		});
	}

	@Transactional
	public void recover(UUID id, Instant cutoff) {
		repository.findForUpdate(id).filter(message -> message.isStale(cutoff)).ifPresent(message -> {
			Instant now = clock.instant();
			Instant retryAt = retryAt(message.getAttemptCount(), now);
			message.deliveryFailed(now, "Delivery attempt timed out", retryAt);
			log.info("Recovered stale message {} as {}", id, message.getStatus());
		});
	}

	private Instant retryAt(int attempt, Instant now) {
		return attempt < properties.maxAttempts() ? now.plus(retryPolicy.delayAfter(attempt)) : null;
	}

	public record Claim(UUID id, String recipient, String body, int attempt) {
	}
}
