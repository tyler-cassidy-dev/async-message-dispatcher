package com.tylercassidy.dispatcher.service;

import com.tylercassidy.dispatcher.model.Message;
import com.tylercassidy.dispatcher.model.MessageStatus;
import com.tylercassidy.dispatcher.repository.MessageRepository;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Slf4j
public class MessageService {
	private final MessageRepository repository;
	private final Clock clock;

	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public Message submit(String recipient, String body, String key) {
		if (key != null) {
			var existing = repository.findByIdempotencyKey(key);
			if (existing.isPresent()) {
				return verifyContent(existing.get(), recipient, body);
			}
		}

		Message message;
		try {
			// A failed insert rolls back before we look up the existing message.
			var createdAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
			message = repository.saveAndFlush(new Message(recipient, body, key, createdAt));
		} catch (DataIntegrityViolationException collision) {
			if (key == null) {
				throw collision;
			}
			return verifyContent(repository.findByIdempotencyKey(key).orElseThrow(() -> collision), recipient, body);
		}
		log.info("Accepted message {}", message.getId());
		return message;
	}

	public Message get(UUID id) {
		return repository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Message not found"));
	}

	public Page<Message> list(MessageStatus status, int page, int size) {
		var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
		return status == null ? repository.findAll(pageable) : repository.findByStatus(status, pageable);
	}

	private Message verifyContent(Message message, String recipient, String body) {
		if (!message.getRecipient().equals(recipient) || !message.getBody().equals(body)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key already used with different content");
		}
		return message;
	}
}
