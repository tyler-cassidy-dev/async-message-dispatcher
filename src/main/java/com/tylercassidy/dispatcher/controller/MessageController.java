package com.tylercassidy.dispatcher.controller;

import com.tylercassidy.dispatcher.dto.MessageDetails;
import com.tylercassidy.dispatcher.dto.SubmitMessage;
import com.tylercassidy.dispatcher.model.Message;
import com.tylercassidy.dispatcher.model.MessageStatus;
import com.tylercassidy.dispatcher.service.MessageService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/messages")
@RequiredArgsConstructor
public class MessageController {
	private final MessageService service;

	@PostMapping
	@SuppressWarnings("unused") // Called by Spring MVC.
	public ResponseEntity<AcceptedMessage> submit(@Valid @RequestBody SubmitMessage request,
		@RequestHeader(value = "Idempotency-Key", required = false)
		@Pattern(regexp = "[!-~]{1," + Message.KEY_LIMIT + "}") String key) {
		Message message = service.submit(request.recipient(), request.body(), key);
		var response = new AcceptedMessage(message.getId(), message.getStatus(), message.getCreatedAt());
		return ResponseEntity.accepted().location(URI.create("/api/messages/" + message.getId())).body(response);
	}

	@GetMapping("/{id}")
	public MessageDetails get(@PathVariable UUID id) {
		return MessageDetails.from(service.get(id));
	}

	@GetMapping
	public MessagePage list(@RequestParam(required = false) MessageStatus status,
		@RequestParam(defaultValue = "0") @Min(0) @Max(Integer.MAX_VALUE / 100) int page,
		@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		var result = service.list(status, page, size).map(MessageDetails::from);
		return new MessagePage(result.getContent(), page, size, result.getTotalElements(), result.getTotalPages());
	}

	public record AcceptedMessage(UUID id, MessageStatus status, Instant createdAt) {
	}

	public record MessagePage(List<MessageDetails> content, int page, int size, long totalElements, int totalPages) {
	}
}
