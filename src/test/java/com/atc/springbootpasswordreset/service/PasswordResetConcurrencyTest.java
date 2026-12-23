package com.atc.springbootpasswordreset.service;

import com.atc.springbootpasswordreset.IntegrationTest;
import com.atc.springbootpasswordreset.exception.InvalidResetTokenException;
import com.atc.springbootpasswordreset.util.ResetTokenUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.verify;

/**
 * Runs the same request from several threads at once to check the row locks in PasswordResetService.
 *
 * <p>Deliberately NOT {@code @Transactional}: the other threads could not see rows from an uncommitted
 * test transaction. Data is committed for real and removed in {@link #cleanUp()}.
 */
@IntegrationTest
class PasswordResetConcurrencyTest {

	private static final int THREADS = 5;

	@Autowired
	private PasswordResetService passwordResetService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@MockitoBean
	private EmailService emailService;

	private long userId;
	private String email;

	@BeforeEach
	void setUp() {
		email = "concurrency-" + UUID.randomUUID() + "@example.com";
		userId = jdbcTemplate.queryForObject(
				"insert into users (username, email, password) values (?, ?, ?) returning id",
				Long.class, "test-user", email, "secret");
	}

	@AfterEach
	void cleanUp() {
		jdbcTemplate.update("delete from password_reset_token where user_id = ?", userId);
		jdbcTemplate.update("delete from users where id = ?", userId);
	}

	@Test
	void sameTokenCanBeUsedOnlyOnceUnderConcurrentRequests() throws Exception {
		String rawToken = insertToken();

		List<Throwable> results = runConcurrently(i ->
				passwordResetService.resetPassword(rawToken, passwordOf(i)));

		List<Integer> winners = new ArrayList<>();
		for (int i = 0; i < THREADS; i++) {
			if (results.get(i) == null) {
				winners.add(i);
			} else {
				assertInstanceOf(InvalidResetTokenException.class, results.get(i));
			}
		}
		assertEquals(1, winners.size(), "exactly one request may use the token");

		String storedHash = jdbcTemplate.queryForObject(
				"select password from users where id = ?", String.class, userId);
		for (int i = 0; i < THREADS; i++) {
			assertEquals(winners.contains(i), passwordEncoder.matches(passwordOf(i), storedHash));
		}
		assertNotNull(jdbcTemplate.queryForObject(
				"select used_at from password_reset_token where user_id = ?", Timestamp.class, userId));
		verify(emailService, after(1000).times(1)).sendPasswordChangedEmail(email);
	}

	@Test
	void concurrentForgotRequestsCreateOnlyOneToken() throws Exception {
		List<Throwable> results = runConcurrently(i -> passwordResetService.requestPasswordReset(email));

		results.forEach(error -> assertNull(error, () -> "unexpected exception: " + error));
		assertEquals(1, jdbcTemplate.queryForObject(
				"select count(*) from password_reset_token where user_id = ?", Integer.class, userId));
		verify(emailService, after(1000).times(1)).sendPasswordResetEmail(eq(email), anyString());
	}

	private static String passwordOf(int thread) {
		return "new-password-" + thread;
	}

	// Committed with JdbcTemplate so every thread can see it; like the service, only the hash is stored.
	private String insertToken() {
		String raw = ResetTokenUtil.generateRawToken();
		Instant now = Instant.now();
		jdbcTemplate.update(
				"insert into password_reset_token (user_id, token_hash, created_at, expires_at) values (?, ?, ?, ?)",
				userId, ResetTokenUtil.sha256Hex(raw),
				Timestamp.from(now), Timestamp.from(now.plus(Duration.ofMinutes(15))));
		return raw;
	}

	// Starts all tasks at the same moment (behind a latch) and returns, per thread, null on success
	// or the exception it threw.
	private static List<Throwable> runConcurrently(IntConsumer task) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(THREADS);
		try {
			CountDownLatch ready = new CountDownLatch(THREADS);
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Throwable>> futures = new ArrayList<>();
			for (int i = 0; i < THREADS; i++) {
				int thread = i;
				futures.add(executor.submit(() -> {
					ready.countDown();
					start.await();
					try {
						task.accept(thread);
						return null;
					} catch (Throwable e) {
						return e;
					}
				}));
			}
			assertTrue(ready.await(10, TimeUnit.SECONDS), "threads did not start");
			start.countDown();

			List<Throwable> results = new ArrayList<>();
			for (Future<Throwable> future : futures) {
				results.add(future.get(10, TimeUnit.SECONDS));
			}
			return results;
		} finally {
			executor.shutdownNow();
		}
	}
}
