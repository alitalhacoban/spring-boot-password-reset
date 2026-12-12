package com.atc.springbootpasswordreset.event;

public record PasswordResetRequestedEvent(String email, String resetUrl) {
}
