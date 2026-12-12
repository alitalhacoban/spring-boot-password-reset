package com.atc.springbootpasswordreset.domain.dto;


public record LoginResponse(String accessToken, String tokenType, long expiresIn) {
}
