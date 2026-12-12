package com.atc.springbootpasswordreset.controller;

import com.atc.springbootpasswordreset.domain.dto.LoginRequest;
import com.atc.springbootpasswordreset.domain.dto.LoginResponse;
import com.atc.springbootpasswordreset.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
public class AuthController {

	private final AuthService authService;

	public AuthController(AuthService authService) {
		this.authService = authService;
	}

	@PostMapping("/login")
	public ResponseEntity<LoginResponse> login(@RequestBody @Valid LoginRequest request) {
		return ResponseEntity.ok(authService.login(request.getEmail(), request.getPassword()));
	}
}
