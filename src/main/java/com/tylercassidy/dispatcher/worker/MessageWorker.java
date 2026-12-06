package com.tylercassidy.dispatcher.worker;

import com.tylercassidy.dispatcher.config.DispatcherProperties;
import com.tylercassidy.dispatcher.delivery.DeliveryProvider;
import com.tylercassidy.dispatcher.delivery.DeliveryProvider.Outcome;
import com.tylercassidy.dispatcher.repository.MessageRepository;
import com.tylercassidy.dispatcher.worker.MessageAttempts.Claim;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class MessageWorker {
	private final MessageRepository repository;
	private final MessageAttempts attempts;
	private final DeliveryProvider provider;
	private final DispatcherProperties properties;
	private final Clock clock;

	@Scheduled(fixedDelayString = "${dispatcher.poll-interval}")
	@SuppressWarnings("unused") // Called by Spring's scheduler.
	public void poll() {
		if (properties.workerEnabled()) {
			processBatch();
		}
	}

	public void processBatch() {
		var batch = PageRequest.ofSize(properties.batchSize());
		Instant now = clock.instant();
		Instant cutoff = now.minus(properties.processingTimeout());
		for (UUID id : repository.findStaleIds(cutoff, batch)) {
			try {
				attempts.recover(id, cutoff);
			} catch (RuntimeException failure) {
				log.error("Could not recover message {}", id, failure);
			}
		}
		for (UUID id : repository.findEligibleIds(now, batch)) {
			try {
				var claim = attempts.claim(id);
				if (claim.isPresent()) {
					deliver(claim.get());
				}
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				return;
			} catch (RuntimeException failure) {
				log.error("Could not process message {}", id, failure);
			}
		}
	}

	private void deliver(Claim claim) throws InterruptedException {
		log.info("Claimed message {} and starting attempt {}", claim.id(), claim.attempt());
		Outcome outcome;
		try {
			outcome = provider.deliver(claim.id(), claim.recipient(), claim.body(), claim.attempt());
		} catch (RuntimeException failure) {
			log.warn("Provider error for message {} ({})", claim.id(), failure.getClass().getSimpleName());
			outcome = Outcome.TRANSIENT_FAILURE;
		}
		attempts.complete(claim, outcome);
	}
}
