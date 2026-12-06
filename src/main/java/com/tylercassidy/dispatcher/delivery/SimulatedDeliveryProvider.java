package com.tylercassidy.dispatcher.delivery;

import com.tylercassidy.dispatcher.config.DispatcherProperties;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SimulatedDeliveryProvider implements DeliveryProvider {
	private final DispatcherProperties properties;

	@Override
	public Outcome deliver(UUID messageId, String recipient, String body, int attempt) throws InterruptedException {
		Thread.sleep(properties.providerLatency());
		return switch (recipient) {
			case "demo-retry" -> attempt == 1 ? Outcome.TRANSIENT_FAILURE : Outcome.DELIVERED;
			case "demo-exhaust" -> Outcome.TRANSIENT_FAILURE;
			case "demo-permanent" -> Outcome.PERMANENT_FAILURE;
			default -> Outcome.DELIVERED;
		};
	}
}
