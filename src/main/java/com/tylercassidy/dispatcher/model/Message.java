package com.tylercassidy.dispatcher.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "outbound_message",
	uniqueConstraints = @UniqueConstraint(name = "uk_message_idempotency_key", columnNames = "idempotency_key"),
	indexes = {
		@Index(name = "ix_message_eligible", columnList = "status, next_eligible_at, id"),
		@Index(name = "ix_message_stale", columnList = "status, last_attempt_at, id")
	})
public class Message {
	public static final int RECIPIENT_LIMIT = 128;
	public static final int BODY_LIMIT = 4000;
	public static final int KEY_LIMIT = 128;

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@SuppressWarnings("unused") // Assigned by Hibernate.
	private UUID id;

	@Column(nullable = false, length = RECIPIENT_LIMIT, updatable = false)
	private String recipient;

	@Column(nullable = false, length = BODY_LIMIT, updatable = false)
	private String body;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private MessageStatus status;

	@Column(nullable = false)
	private int attemptCount;

	@Column(nullable = false, updatable = false)
	private Instant createdAt;

	@Column(nullable = false)
	private Instant updatedAt;

	private Instant nextEligibleAt;
	private Instant lastAttemptAt;
	private Instant deliveredAt;

	@Column(length = 256)
	private String lastError;

	@Column(length = KEY_LIMIT, updatable = false)
	private String idempotencyKey;

	public Message(String recipient, String body, String idempotencyKey, Instant now) {
		this.recipient = recipient;
		this.body = body;
		this.idempotencyKey = idempotencyKey;
		status = MessageStatus.PENDING;
		createdAt = now;
		updatedAt = now;
		nextEligibleAt = now;
	}

	public boolean claim(Instant now) {
		if ((status != MessageStatus.PENDING && status != MessageStatus.RETRY_PENDING) || nextEligibleAt.isAfter(now)) {
			return false;
		}
		status = MessageStatus.PROCESSING;
		attemptCount++;
		lastAttemptAt = now;
		updatedAt = now;
		nextEligibleAt = null;
		return true;
	}

	public boolean isProcessingAttempt(int attempt) {
		return status == MessageStatus.PROCESSING && attemptCount == attempt;
	}

	public boolean isStale(Instant cutoff) {
		return status == MessageStatus.PROCESSING && !lastAttemptAt.isAfter(cutoff);
	}

	public void delivered(Instant now) {
		requireProcessing();
		status = MessageStatus.DELIVERED;
		updatedAt = now;
		deliveredAt = now;
	}

	public void deliveryFailed(Instant now, String error, Instant retryAt) {
		requireProcessing();
		status = retryAt == null ? MessageStatus.FAILED : MessageStatus.RETRY_PENDING;
		updatedAt = now;
		lastError = error;
		nextEligibleAt = retryAt;
	}

	private void requireProcessing() {
		if (status != MessageStatus.PROCESSING) {
			throw new IllegalStateException("Only a processing message can record a delivery result");
		}
	}
}
