package com.atc.springbootpasswordreset.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.ToString;

@Data
public class ResetPasswordRequest {

    @NotBlank(message = "Token is required.")
    @ToString.Exclude
    private String token;

    // @Size counts characters, but BCrypt accepts at most 72 *bytes*, and non-ASCII characters
    // take 2-4 bytes in UTF-8, so a 64-character password can exceed 72 bytes. The byte limit is
    // therefore checked separately in PasswordResetService.
    @NotBlank(message = "New password is required.")
    @Size(min = 8, max = 64, message = "Password must be between 8 and 64 characters.")
    @ToString.Exclude
    private String newPassword;
}
