package com.atc.springbootpasswordreset.domain.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ForgotPasswordRequest{
	@NotBlank(message = "Email is required.")
	@Email(message = "Email must be a valid email address.")
	private String email;

	// Trimmed on input so that @Email validates " user@example.com " as a valid address.
	public void setEmail(String email) {
		this.email = email == null ? null : email.trim();
	}
}
