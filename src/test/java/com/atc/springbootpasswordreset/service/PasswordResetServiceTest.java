package com.atc.springbootpasswordreset.service;

import com.atc.springbootpasswordreset.IntegrationTest;
import com.atc.springbootpasswordreset.domain.entity.PasswordResetToken;
import com.atc.springbootpasswordreset.domain.entity.User;
import com.atc.springbootpasswordreset.exception.InvalidPasswordException;
import com.atc.springbootpasswordreset.exception.InvalidResetTokenException;
import com.atc.springbootpasswordreset.repository.PasswordResetRepository;
import com.atc.springbootpasswordreset.repository.UserRepository;
import com.atc.springbootpasswordreset.util.ResetTokenUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@IntegrationTest
@Transactional
class PasswordResetServiceTest {

	@Autowired
	private PasswordResetService passwordResetService;

	@Autowired
	private PasswordResetRepository passwordResetRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private PasswordResetTokenCleanup passwordResetTokenCleanup;

	// Do not send real emails in tests.
	@MockitoBean
	private EmailService emailService;

	private User user;

	@BeforeEach
	void setUp() {
		user = insertUser("reset-" + UUID.randomUUID() + "@example.com");
	}

	// The test transaction is rolled back at the end.
	private User insertUser(String email) {
		Long id = jdbcTemplate.queryForObject(
				"insert into users (username, email, password) values (?, ?, ?) returning id",
				Long.class, "test-user", email, "secret");
		return userRepository.findById(id).orElseThrow();
	}

	// ---------- email normalization ----------

	@Test
	void requestWithDifferentCaseAndWhitespaceFindsUser() {
		passwordResetService.requestPasswordReset("  " + user.getEmail().toUpperCase(Locale.ROOT) + " ");

		assertEquals(1, tokensOfUser().size());
	}

	@Test
	void uppercaseIIsMatchedUnderTurkishDefaultLocale() {
		User ali = insertUser("ali-" + UUID.randomUUID() + "@gmail.com");
		Locale original = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag("tr-TR"));
			passwordResetService.requestPasswordReset(ali.getEmail().toUpperCase(Locale.ROOT));
		} finally {
			Locale.setDefault(original);
		}

		assertEquals(1, passwordResetRepository.findAll().stream()
				.filter(t -> t.getUser().getId().equals(ali.getId()))
				.count());
	}

	@Test
	void emailIsStoredNormalizedWhenEntityIsSaved() {
		String mixedCase = "  Mixed-" + UUID.randomUUID() + "@Example.COM ";
		user.setEmail(mixedCase);
		userRepository.saveAndFlush(user);

		String stored = jdbcTemplate.queryForObject("select email from users where id = ?", String.class, user.getId());
		assertEquals(mixedCase.trim().toLowerCase(Locale.ROOT), stored);
	}

	// Enforced by the users_email_lower_uq index from the Liquibase changelog.
	@Test
	void sameEmailWithDifferentCaseCannotBeInsertedTwice() {
		assertThrows(DataIntegrityViolationException.class,
				() -> insertUser(user.getEmail().toUpperCase(Locale.ROOT)));
	}

	@Test
	void onlyLatestTokenStaysActiveAfterRepeatedRequests() {
		passwordResetService.requestPasswordReset(user.getEmail());
		backdateTokens(Duration.ofMinutes(2));
		passwordResetService.requestPasswordReset(user.getEmail());
		backdateTokens(Duration.ofMinutes(2));
		passwordResetService.requestPasswordReset(user.getEmail());

		List<PasswordResetToken> tokens = tokensOfUser();

		assertEquals(3, tokens.size());
		List<PasswordResetToken> active = tokens.stream().filter(t -> t.getUsedAt() == null).toList();
		assertEquals(1, active.size());
		assertEquals(tokens.getLast().getId(), active.getFirst().getId());
	}

	@Test
	void alreadyExpiredTokenIsNotTouched() {
		PasswordResetToken expired = new PasswordResetToken();
		expired.setUser(user);
		expired.setTokenHash(ResetTokenUtil.sha256Hex(ResetTokenUtil.generateRawToken()));
		expired.setCreatedAt(Instant.now().minus(Duration.ofHours(2)));
		expired.setExpiresAt(Instant.now().minus(Duration.ofHours(1)));
		expired = passwordResetRepository.saveAndFlush(expired);

		passwordResetService.requestPasswordReset(user.getEmail());

		PasswordResetToken reloaded = passwordResetRepository.findById(expired.getId()).orElseThrow();
		assertNull(reloaded.getUsedAt());

		List<PasswordResetToken> tokens = tokensOfUser();
		assertEquals(2, tokens.size());
		assertNull(tokens.getLast().getUsedAt());
	}

	@Test
	void activeTokenIsClosedWithUsedAt() {
		passwordResetService.requestPasswordReset(user.getEmail());
		backdateTokens(Duration.ofMinutes(2));
		passwordResetService.requestPasswordReset(user.getEmail());

		List<PasswordResetToken> tokens = tokensOfUser();
		assertNotNull(tokens.getFirst().getUsedAt());
		assertNull(tokens.getLast().getUsedAt());
	}

	// ---------- per-email rate limit (cooldown 60s, at most 5 per hour by default) ----------

	@Test
	void secondRequestWithinCooldownCreatesNoTokenAndKeepsFirstLinkValid() {
		passwordResetService.requestPasswordReset(user.getEmail());
		passwordResetService.requestPasswordReset(user.getEmail());

		List<PasswordResetToken> tokens = tokensOfUser();
		assertEquals(1, tokens.size());
		assertNull(tokens.getFirst().getUsedAt());
	}

	@Test
	void requestAfterCooldownCreatesNewToken() {
		passwordResetService.requestPasswordReset(user.getEmail());
		backdateTokens(Duration.ofSeconds(61));
		passwordResetService.requestPasswordReset(user.getEmail());

		assertEquals(2, tokensOfUser().size());
	}

	@Test
	void hourlyLimitStopsFurtherTokensUntilTheHourHasPassed() {
		for (int i = 0; i < 6; i++) {
			passwordResetService.requestPasswordReset(user.getEmail());
			backdateTokens(Duration.ofMinutes(2));
		}
		assertEquals(5, tokensOfUser().size());

		backdateTokens(Duration.ofHours(1));
		passwordResetService.requestPasswordReset(user.getEmail());
		assertEquals(6, tokensOfUser().size());
	}

	@Test
	void limitIsPerUser() {
		User other = insertUser("other-" + UUID.randomUUID() + "@example.com");

		passwordResetService.requestPasswordReset(user.getEmail());
		passwordResetService.requestPasswordReset(other.getEmail());

		assertEquals(1, tokensOfUser().size());
		assertEquals(1, jdbcTemplate.queryForObject(
				"select count(*) from password_reset_token where user_id = ?", Integer.class, other.getId()));
	}

	// ---------- resetPassword ----------

	@Test
	void validTokenChangesPasswordAndMarksTokenUsed() {
		String raw = createToken(Instant.now().plus(Duration.ofMinutes(10))).raw();

		passwordResetService.resetPassword(raw, "new-password-123");

		User reloaded = userRepository.findById(user.getId()).orElseThrow();
		assertTrue(passwordEncoder.matches("new-password-123", reloaded.getPassword()));
		assertFalse(reloaded.getPassword().contains("new-password-123"), "password must not be stored as plain text");
		assertNotNull(tokensOfUser().getFirst().getUsedAt());
	}

	@Test
	void tokenCannotBeUsedTwice() {
		String raw = createToken(Instant.now().plus(Duration.ofMinutes(10))).raw();
		passwordResetService.resetPassword(raw, "new-password-123");

		assertThrows(InvalidResetTokenException.class,
				() -> passwordResetService.resetPassword(raw, "other-password-456"));

		User reloaded = userRepository.findById(user.getId()).orElseThrow();
		assertTrue(passwordEncoder.matches("new-password-123", reloaded.getPassword()));
	}

	@Test
	void expiredTokenIsRejected() {
		String raw = createToken(Instant.now().minus(Duration.ofMinutes(1))).raw();

		assertThrows(InvalidResetTokenException.class,
				() -> passwordResetService.resetPassword(raw, "new-password-123"));
		assertEquals("secret", userRepository.findById(user.getId()).orElseThrow().getPassword());
	}

	@Test
	void unknownTokenIsRejected() {
		assertThrows(InvalidResetTokenException.class,
				() -> passwordResetService.resetPassword(ResetTokenUtil.generateRawToken(), "new-password-123"));
	}

	@Test
	void otherActiveTokensAreClosedAfterReset() {
		CreatedToken first = createToken(Instant.now().plus(Duration.ofMinutes(10)));
		CreatedToken second = createToken(Instant.now().plus(Duration.ofMinutes(10)));

		passwordResetService.resetPassword(second.raw(), "new-password-123");

		assertNotNull(passwordResetRepository.findById(first.id()).orElseThrow().getUsedAt());
		assertThrows(InvalidResetTokenException.class,
				() -> passwordResetService.resetPassword(first.raw(), "other-password-456"));
	}

	@Test
	void passwordOver72BytesIsRejectedAndTokenStaysUsable() {
		String raw = createToken(Instant.now().plus(Duration.ofMinutes(10))).raw();
		String multiBytePassword = "é".repeat(40); // 40 characters (passes @Size) but 80 bytes

		assertThrows(InvalidPasswordException.class,
				() -> passwordResetService.resetPassword(raw, multiBytePassword));

		// A password error must not burn the token; the user should be able to fix it and retry.
		assertNull(tokensOfUser().getFirst().getUsedAt());
		passwordResetService.resetPassword(raw, "new-password-123");
	}

	// ---------- scheduled cleanup ----------

	@Test
	void cleanupDeletesOnlyTokensExpiredMoreThanADayAgo() {
		Long old = createToken(Instant.now().minus(Duration.ofDays(2))).id();
		Long recentlyExpired = createToken(Instant.now().minus(Duration.ofHours(1))).id();
		Long active = createToken(Instant.now().plus(Duration.ofMinutes(10))).id();

		passwordResetTokenCleanup.deleteOldTokens();

		List<Long> remaining = tokensOfUser().stream().map(PasswordResetToken::getId).toList();
		assertEquals(List.of(recentlyExpired, active), remaining);
		assertFalse(remaining.contains(old));
	}

	private record CreatedToken(Long id, String raw) {}

	// Created by hand so the test knows the raw token; like the service, only the hash is stored.
	private CreatedToken createToken(Instant expiresAt) {
		String raw = ResetTokenUtil.generateRawToken();
		PasswordResetToken token = new PasswordResetToken();
		token.setUser(user);
		token.setTokenHash(ResetTokenUtil.sha256Hex(raw));
		token.setCreatedAt(Instant.now());
		token.setExpiresAt(expiresAt);
		token = passwordResetRepository.saveAndFlush(token);
		return new CreatedToken(token.getId(), raw);
	}

	// Moves the user's tokens into the past, as if the given time had passed (to get past the cooldown).
	private void backdateTokens(Duration by) {
		jdbcTemplate.update(
				"update password_reset_token set created_at = created_at - make_interval(secs => ?) where user_id = ?",
				(double) by.toSeconds(), user.getId());
	}

	private List<PasswordResetToken> tokensOfUser() {
		return passwordResetRepository.findAll().stream()
				.filter(t -> t.getUser().getId().equals(user.getId()))
				.sorted(Comparator.comparing(PasswordResetToken::getId))
				.toList();
	}
}
