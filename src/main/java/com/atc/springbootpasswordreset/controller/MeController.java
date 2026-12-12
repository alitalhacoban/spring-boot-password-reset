package com.atc.springbootpasswordreset.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;


@RestController
public class MeController {

	@GetMapping("/me")
	public ResponseEntity<Map<String, String>> me(@AuthenticationPrincipal Jwt jwt) {
		return ResponseEntity.ok(Map.of(
				"id", jwt.getSubject(),
				"email", jwt.getClaimAsString("email")));
	}
}
