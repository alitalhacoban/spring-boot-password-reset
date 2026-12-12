package com.atc.springbootpasswordreset.service;

import com.atc.springbootpasswordreset.repository.PasswordResetRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;


@Slf4j
@Component
public class PasswordResetTokenCleanup {

	// Expired tokens are kept for a day, not deleted at expiry: the per-email limit in
	// PasswordResetService counts the tokens created in the last hour, expired ones included.
	private static final Duration RETENTION = Duration.ofDays(1);

	private final PasswordResetRepository passwordResetRepository;
	private final Clock clock;

	public PasswordResetTokenCleanup(PasswordResetRepository passwordResetRepository, Clock clock) {
		this.passwordResetRepository = passwordResetRepository;
		this.clock = clock;
	}

	@Scheduled(cron = "${app.password-reset.cleanup-cron:0 0 3 * * *}")
	@Transactional
	public void deleteOldTokens() {
		int deleted = passwordResetRepository.deleteExpiredBefore(Instant.now(clock).minus(RETENTION));
		log.info("Deleted {} expired password reset tokens", deleted);
	}
}
