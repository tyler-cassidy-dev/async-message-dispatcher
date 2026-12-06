package com.tylercassidy.dispatcher;

import com.tylercassidy.dispatcher.delivery.SimulatedDeliveryProvider;
import com.tylercassidy.dispatcher.model.MessageStatus;
import com.tylercassidy.dispatcher.repository.MessageRepository;
import com.tylercassidy.dispatcher.service.MessageService;
import com.tylercassidy.dispatcher.worker.MessageAttempts;
import com.tylercassidy.dispatcher.worker.MessageWorker;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
	"spring.datasource.url=jdbc:h2:mem:dispatcher-test",
	"spring.jpa.hibernate.ddl-auto=create-drop",
	"dispatcher.worker-enabled=false",
	"dispatcher.provider-latency=0ms"
})
@AutoConfigureMockMvc
@MockitoBean(types = Clock.class)
@MockitoSpyBean(types = SimulatedDeliveryProvider.class)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
class DispatcherIntegrationTest {
	private static final String MESSAGES = "/api/messages";
	private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

	private final MockMvc mvc;
	private final MessageRepository repository;
	private final MessageService service;
	private final MessageAttempts attempts;
	private final MessageWorker worker;
	private final Clock clock;
	private final SimulatedDeliveryProvider provider;

	@BeforeEach
	void resetMessagesAndTime() {
		repository.deleteAll();
		when(clock.instant()).thenReturn(NOW);
	}

	@Test
	void acceptsMessageAndReturnsItsLocation() throws Exception {
		var result = mvc.perform(submission("recipient", "body"))
			.andExpect(status().isAccepted())
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.createdAt").value(NOW.toString()))
			.andReturn();
		String location = result.getResponse().getHeader("Location");
		assertThat(location).startsWith(MESSAGES + "/");
		mvc.perform(get(location))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.recipient").value("recipient"))
			.andExpect(jsonPath("$.body").value("body"))
			.andExpect(jsonPath("$.attemptCount").value(0));
	}

	@Test
	void rejectsInvalidRequestsWithProblemDetails() throws Exception {
		mvc.perform(submission(" ", "body"))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
		mvc.perform(post(MESSAGES).contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest());
		mvc.perform(submission("recipient", "a".repeat(4001)))
			.andExpect(status().isBadRequest());
		mvc.perform(submission("recipient", "body").header("Idempotency-Key", "invalid key"))
			.andExpect(status().isBadRequest());
		mvc.perform(get(MESSAGES + "/invalid"))
			.andExpect(status().isBadRequest());
		mvc.perform(get(MESSAGES).param("size", "101"))
			.andExpect(status().isBadRequest());
		assertThat(repository.count()).isZero();
	}

	@Test
	void returnsNotFoundForUnknownMessage() throws Exception {
		mvc.perform(get(MESSAGES + "/" + UUID.randomUUID()))
			.andExpect(status().isNotFound())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	@Test
	void listsNewestMessagesFirstAndFiltersByStatus() throws Exception {
		var delivered = service.submit("recipient", "first", null);
		worker.processBatch();
		when(clock.instant()).thenReturn(NOW.plusSeconds(1));
		var pending = service.submit("recipient", "second", null);

		mvc.perform(get(MESSAGES).param("size", "1"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
			.andExpect(jsonPath("$.content[0].id").value(pending.getId().toString()));
		mvc.perform(get(MESSAGES).param("size", "1").param("page", "1"))
			.andExpect(jsonPath("$.content[0].id").value(delivered.getId().toString()));
		mvc.perform(get(MESSAGES).param("status", "DELIVERED"))
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].id").value(delivered.getId().toString()));
	}

	@Test
	void reusesTheSameMessageAndRejectsConflictingContent() throws Exception {
		var first = mvc.perform(submission("recipient", "body").header("Idempotency-Key", "request-1"))
			.andExpect(status().isAccepted()).andReturn();
		mvc.perform(submission("recipient", "body").header("Idempotency-Key", "request-1"))
			.andExpect(status().isAccepted())
			.andExpect(header().string("Location", first.getResponse().getHeader("Location")));
		mvc.perform(submission("recipient", "different").header("Idempotency-Key", "request-1"))
			.andExpect(status().isConflict());
		assertThat(repository.count()).isEqualTo(1);
	}

	@Test
	void competingClaimsHaveOneWinner() throws Exception {
		UUID id = service.submit("recipient", "body", null).getId();
		assertThat(race(() -> attempts.claim(id).isPresent())).containsExactlyInAnyOrder(true, false);
		assertThat(service.get(id).isProcessingAttempt(1)).isTrue();
	}

	@Test
	void concurrentSubmissionsWithTheSameKeyReturnOneMessage() throws Exception {
		var ids = race(() -> service.submit("recipient", "body", "concurrent-key").getId());
		assertThat(ids.get(0)).isEqualTo(ids.get(1));
		assertThat(repository.count()).isEqualTo(1);
	}

	@Test
	void callsProviderAfterCommittingClaimAndRecordsSuccess() throws Exception {
		var result = mvc.perform(submission("recipient", "body")).andExpect(status().isAccepted()).andReturn();
		String location = result.getResponse().getHeader("Location");
		UUID id = UUID.fromString(location.substring(MESSAGES.length() + 1));
		doAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
			assertThat(service.get(id).isProcessingAttempt(1)).isTrue();
			return invocation.callRealMethod();
		}).when(provider).deliver(eq(id), eq("recipient"), eq("body"), eq(1));

		try (var executor = Executors.newSingleThreadExecutor()) {
			executor.submit(worker::processBatch).get(10, TimeUnit.SECONDS);
		}
		mvc.perform(get(location))
			.andExpect(jsonPath("$.status").value("DELIVERED"))
			.andExpect(jsonPath("$.attemptCount").value(1));
	}

	@Test
	void workerWaitsUntilRetryIsDueAndThenDelivers() {
		UUID id = service.submit("demo-retry", "body", null).getId();
		worker.processBatch();
		assertThat(service.get(id).getStatus()).isEqualTo(MessageStatus.RETRY_PENDING);
		worker.processBatch();
		assertThat(service.get(id).getAttemptCount()).isEqualTo(1);

		when(clock.instant()).thenReturn(NOW.plusSeconds(2));
		worker.processBatch();
		assertThat(service.get(id).getStatus()).isEqualTo(MessageStatus.DELIVERED);
		assertThat(service.get(id).getAttemptCount()).isEqualTo(2);
	}

	@Test
	void workerRecoversAStaleClaimBeforeTheNextAttempt() {
		UUID id = service.submit("recipient", "body", null).getId();
		var oldClaim = attempts.claim(id).orElseThrow();
		when(clock.instant()).thenReturn(NOW.plusSeconds(60));
		worker.processBatch();
		assertThat(service.get(id).getStatus()).isEqualTo(MessageStatus.RETRY_PENDING);
		assertThat(service.get(id).getAttemptCount()).isEqualTo(1);

		when(clock.instant()).thenReturn(NOW.plusSeconds(62));
		var newClaim = attempts.claim(id).orElseThrow();
		attempts.complete(oldClaim, SimulatedDeliveryProvider.Outcome.DELIVERED);
		assertThat(service.get(id).isProcessingAttempt(newClaim.attempt())).isTrue();
	}

	private MockHttpServletRequestBuilder submission(String recipient, String body) {
		return post(MESSAGES).contentType(MediaType.APPLICATION_JSON)
			.content("{\"recipient\":\"%s\",\"body\":\"%s\"}".formatted(recipient, body));
	}

	private <T> List<T> race(Callable<T> action) throws Exception {
		var start = new CyclicBarrier(2);
		Callable<T> competitor = () -> {
			start.await(5, TimeUnit.SECONDS);
			return action.call();
		};
		try (var executor = Executors.newFixedThreadPool(2)) {
			var first = executor.submit(competitor);
			var second = executor.submit(competitor);
			return List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
		}
	}
}
