package com.atc.springbootpasswordreset.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;


@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(InvalidResetTokenException.class)
	public ResponseEntity<Map<String, Object>> handleInvalidToken(InvalidResetTokenException e) {
		return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
	}

	@ExceptionHandler(InvalidPasswordException.class)
	public ResponseEntity<Map<String, Object>> handleInvalidPassword(InvalidPasswordException e) {
		return ResponseEntity.badRequest().body(Map.of(
				"message", "Invalid request.",
				"errors", Map.of("newPassword", e.getMessage())));
	}

	// Login failures (unknown email, wrong password, ...) all get the same 401 answer,
	// so the client cannot tell which emails are registered.
	@ExceptionHandler(AuthenticationException.class)
	public ResponseEntity<Map<String, Object>> handleAuthentication(AuthenticationException e) {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
				.body(Map.of("message", "Invalid email or password."));
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException e) {
		// A field can violate several rules at once (e.g. "  " breaks both @NotBlank and @Size).
		// Only the first message per field is kept.
		Map<String, String> errors = new LinkedHashMap<>();
		for (FieldError fieldError : e.getBindingResult().getFieldErrors()) {
			errors.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
		}
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
				"message", "Invalid request.",
				"errors", errors));
	}
}
