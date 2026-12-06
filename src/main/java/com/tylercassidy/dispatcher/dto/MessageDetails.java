package com.tylercassidy.dispatcher.dto;

import com.tylercassidy.dispatcher.model.Message;
import com.tylercassidy.dispatcher.model.MessageStatus;
import java.time.Instant;
import java.util.UUID;

public record MessageDetails(UUID id, String recipient, String body, MessageStatus status, int attemptCount,
	Instant createdAt, Instant updatedAt, Instant nextRetryAt, Instant lastAttemptAt, Instant deliveredAt, String lastError) {

	public static MessageDetails from(Message message) {
		Instant nextRetryAt = message.getStatus() == MessageStatus.RETRY_PENDING ? message.getNextEligibleAt() : null;
		return new MessageDetails(message.getId(), message.getRecipient(), message.getBody(), message.getStatus(),
			message.getAttemptCount(), message.getCreatedAt(), message.getUpdatedAt(), nextRetryAt,
			message.getLastAttemptAt(), message.getDeliveredAt(), message.getLastError());
	}
}
