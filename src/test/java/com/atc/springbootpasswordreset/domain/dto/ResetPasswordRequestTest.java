package com.atc.springbootpasswordreset.domain.dto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

class ResetPasswordRequestTest {

	@Test
	void toStringDoesNotExposeTokenOrPassword() {
		ResetPasswordRequest request = new ResetPasswordRequest();
		request.setToken("secret-token-value");
		request.setNewPassword("secret-password-123");

		String text = request.toString();

		assertFalse(text.contains("secret-token-value"));
		assertFalse(text.contains("secret-password-123"));
	}
}
