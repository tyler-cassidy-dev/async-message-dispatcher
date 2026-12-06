package com.tylercassidy.dispatcher.dto;

import com.tylercassidy.dispatcher.model.Message;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SubmitMessage(
	@NotBlank @Size(max = Message.RECIPIENT_LIMIT) String recipient,
	@NotBlank @Size(max = Message.BODY_LIMIT) String body) {
}
