package com.tylercassidy.dispatcher.delivery;

import java.util.UUID;

public interface DeliveryProvider {
	Outcome deliver(UUID messageId, String recipient, String body, int attempt) throws InterruptedException;

	enum Outcome {
		DELIVERED, TRANSIENT_FAILURE, PERMANENT_FAILURE
	}
}
