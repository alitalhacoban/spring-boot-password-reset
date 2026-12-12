package com.atc.springbootpasswordreset.event;

import com.atc.springbootpasswordreset.IntegrationTest;
import com.atc.springbootpasswordreset.service.EmailService;
import com.atc.springbootpasswordreset.service.PasswordResetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Checks the AFTER_COMMIT email path end to end.
 *
 * <p>Deliberately NOT {@code @Transactional}: a test transaction is rolled back, so AFTER_COMMIT listeners
 * would never run. Data is committed for real and removed in {@link #cleanUp()}.
 */
@IntegrationTest
class AfterCommitEmailTest {

	@Autowired
	private PasswordResetService passwordResetService;

	@Autowired
	private AfterCommitEventPublisher afterCommitEventPublisher;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private PlatformTransactionManager transactionManager;

	// Do not send real emails in tests; the listener runs @Async, so verify with timeout()/after().
	@MockitoBean
	private EmailService emailService;

	private long userId;
	private String email;

	@BeforeEach
	void setUp() {
		email = "after-commit-" + UUID.randomUUID() + "@example.com";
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
	void publishingOutsideTransactionFailsInsteadOfDroppingEvent() {
		assertThrows(IllegalTransactionStateException.class,
				() -> afterCommitEventPublisher.publish(new PasswordResetRequestedEvent(email, "http://x")));

		verifyNoInteractions(emailService);
	}

	@Test
	void resetEmailIsSentAfterCommit() {
		passwordResetService.requestPasswordReset(email);

		verify(emailService, timeout(5000)).sendPasswordResetEmail(eq(email), contains("token="));
	}

	@Test
	void noEmailIsSentWhenTransactionRollsBack() {
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			passwordResetService.requestPasswordReset(email);
			status.setRollbackOnly();
		});

		verify(emailService, after(1000).never()).sendPasswordResetEmail(anyString(), anyString());
		assertEquals(0, jdbcTemplate.queryForObject(
				"select count(*) from password_reset_token where user_id = ?", Integer.class, userId));
	}
}
