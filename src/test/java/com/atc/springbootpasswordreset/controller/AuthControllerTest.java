package com.atc.springbootpasswordreset.controller;

import com.atc.springbootpasswordreset.IntegrationTest;
import com.atc.springbootpasswordreset.service.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
@AutoConfigureMockMvc
@Transactional
class AuthControllerTest {

	private static final String PASSWORD = "correct-password-123";
	private static final Pattern ACCESS_TOKEN = Pattern.compile("\"accessToken\"\\s*:\\s*\"([^\"]+)\"");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Value("${app.jwt.issuer}")
	private String issuer;

	// Do not send real emails in tests.
	@MockitoBean
	private EmailService emailService;

	private Long userId;
	private String email;

	// Rolled back after each test. MockMvc runs in the test thread, so it sees the uncommitted row.
	@BeforeEach
	void setUp() {
		email = "login-" + UUID.randomUUID() + "@example.com";
		userId = jdbcTemplate.queryForObject(
				"insert into users (username, email, password) values (?, ?, ?) returning id",
				Long.class, "login-user", email, passwordEncoder.encode(PASSWORD));
	}

	private String loginBody(String email, String password) {
		return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
	}

	private String login(String email, String password) throws Exception {
		MvcResult result = mockMvc.perform(post("/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(loginBody(email, password)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tokenType").value("Bearer"))
				.andExpect(jsonPath("$.expiresIn").value(Duration.ofMinutes(15).toSeconds()))
				.andReturn();
		Matcher matcher = ACCESS_TOKEN.matcher(result.getResponse().getContentAsString());
		assertTrue(matcher.find(), "response contains an access token");
		return matcher.group(1);
	}

	private String encodeToken(Instant issuedAt, Instant expiresAt) {
		JwtClaimsSet claims = JwtClaimsSet.builder()
				.issuer(issuer)
				.subject(String.valueOf(userId))
				.claim("email", email)
				.issuedAt(issuedAt)
				.expiresAt(expiresAt)
				.build();
		return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
				.getTokenValue();
	}

	// ---------- login ----------

	@Test
	void validCredentialsReturnTokenThatWorksOnMe() throws Exception {
		String token = login(email, PASSWORD);

		mockMvc.perform(get("/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(String.valueOf(userId)))
				.andExpect(jsonPath("$.email").value(email));
	}

	@Test
	void emailWithDifferentCaseAndWhitespaceCanLogIn() throws Exception {
		login("  " + email.toUpperCase(Locale.ROOT) + " ", PASSWORD);
	}

	@Test
	void wrongPasswordReturns401() throws Exception {
		mockMvc.perform(post("/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(loginBody(email, "wrong-password")))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("Invalid email or password."));
	}

	@Test
	void unknownEmailReturnsSameResponseAsWrongPassword() throws Exception {
		mockMvc.perform(post("/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(loginBody("nobody-" + UUID.randomUUID() + "@example.com", PASSWORD)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("Invalid email or password."));
	}

	@Test
	void passwordOver72BytesIsRejectedAsBadCredentials() throws Exception {
		mockMvc.perform(post("/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(loginBody(email, "ş".repeat(40))))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("Invalid email or password."));
	}

	@Test
	void invalidLoginRequestReturns400WithFieldErrors() throws Exception {
		mockMvc.perform(post("/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(loginBody("not-an-email", "")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.email").value("Email must be a valid email address."))
				.andExpect(jsonPath("$.errors.password").value("Password is required."));
	}

	// ---------- protected endpoint ----------

	@Test
	void meWithoutTokenReturns401WithJsonBody() throws Exception {
		mockMvc.perform(get("/me"))
				.andExpect(status().isUnauthorized())
				.andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("Bearer")))
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.message").value("Authentication is required."));
	}

	@Test
	void meWithTamperedTokenReturns401() throws Exception {
		String token = login(email, PASSWORD);
		// Change the first character of the signature. Not the last one: its lowest 2 bits are unused
		// padding in base64url, so e.g. A <-> B would leave the signature bytes unchanged (flaky test).
		int signatureStart = token.lastIndexOf('.') + 1;
		char first = token.charAt(signatureStart);
		String tampered = token.substring(0, signatureStart) + (first == 'A' ? 'B' : 'A') + token.substring(signatureStart + 1);

		mockMvc.perform(get("/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("Authentication is required."));
	}

	@Test
	void meWithExpiredTokenReturns401() throws Exception {
		Instant past = Instant.now().minus(Duration.ofHours(2));
		String expired = encodeToken(past, past.plus(Duration.ofMinutes(15)));

		mockMvc.perform(get("/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + expired))
				.andExpect(status().isUnauthorized());
	}

	// ---------- public endpoints stay public ----------

	@Test
	void forgotPasswordWorksWithoutToken() throws Exception {
		mockMvc.perform(post("/password/forgot")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"email\":\"" + email + "\"}"))
				.andExpect(status().isOk());
	}

	@Test
	void wrongMethodOnPublicEndpointStays405() throws Exception {
		mockMvc.perform(get("/password/forgot"))
				.andExpect(status().isMethodNotAllowed());
	}

	@Test
	void malformedJsonOnPublicEndpointStays400() throws Exception {
		mockMvc.perform(post("/password/reset")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{not json"))
				.andExpect(status().isBadRequest());
	}
}
