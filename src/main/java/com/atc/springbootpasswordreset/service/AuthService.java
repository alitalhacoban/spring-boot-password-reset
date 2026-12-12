package com.atc.springbootpasswordreset.service;

import com.atc.springbootpasswordreset.domain.dto.LoginResponse;
import com.atc.springbootpasswordreset.security.AppUserPrincipal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Service
public class AuthService {

	// BCrypt only looks at the first 72 bytes; longer input can never be a valid stored password.
	private static final int BCRYPT_MAX_BYTES = 72;

	private final AuthenticationManager authenticationManager;
	private final JwtEncoder jwtEncoder;
	private final Clock clock;
	private final String issuer;
	private final Duration accessTokenTtl;

	public AuthService(AuthenticationManager authenticationManager,
					   JwtEncoder jwtEncoder,
					   Clock clock,
					   @Value("${app.jwt.issuer}") String issuer,
					   @Value("${app.jwt.access-token-ttl:15m}") Duration accessTokenTtl) {
		this.authenticationManager = authenticationManager;
		this.jwtEncoder = jwtEncoder;
		this.clock = clock;
		this.issuer = issuer;
		this.accessTokenTtl = accessTokenTtl;
	}


	public LoginResponse login(String email, String password) {
		if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
			throw new BadCredentialsException("Invalid email or password.");
		}

		Authentication authentication = authenticationManager.authenticate(
				UsernamePasswordAuthenticationToken.unauthenticated(email, password));
		AppUserPrincipal principal = (AppUserPrincipal) authentication.getPrincipal();

		Instant now = clock.instant();
		JwtClaimsSet claims = JwtClaimsSet.builder()
				.issuer(issuer)
				.subject(String.valueOf(principal.getId()))
				.claim("email", principal.getEmail())
				.issuedAt(now)
				.expiresAt(now.plus(accessTokenTtl))
				.build();
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();

		return new LoginResponse(token, "Bearer", accessTokenTtl.toSeconds());
	}
}
