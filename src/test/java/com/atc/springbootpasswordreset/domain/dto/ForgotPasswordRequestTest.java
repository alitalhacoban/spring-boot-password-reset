package com.atc.springbootpasswordreset.domain.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForgotPasswordRequestTest {

	private static ValidatorFactory factory;
	private static Validator validator;

	@BeforeAll
	static void setUpValidator() {
		factory = Validation.buildDefaultValidatorFactory();
		validator = factory.getValidator();
	}

	@AfterAll
	static void closeValidator() {
		factory.close();
	}

	@Test
	void surroundingWhitespaceIsTrimmedBeforeValidation() {
		ForgotPasswordRequest request = new ForgotPasswordRequest();
		request.setEmail("  ali@gmail.com  ");

		assertEquals("ali@gmail.com", request.getEmail());
		assertTrue(validator.validate(request).isEmpty());
	}

	@Test
	void whitespaceOnlyEmailIsStillRejected() {
		ForgotPasswordRequest request = new ForgotPasswordRequest();
		request.setEmail("   ");

		assertFalse(validator.validate(request).isEmpty());
	}
}
