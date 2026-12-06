package com.tylercassidy.dispatcher.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(100)
@RestControllerAdvice
@Slf4j
@SuppressWarnings("unused") // Registered by Spring MVC.
public class ApiErrors {
	@ExceptionHandler(Exception.class)
	public ProblemDetail unexpected(Exception failure) {
		log.error("Unexpected API error", failure);
		return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred");
	}
}
