package com.atc.springbootpasswordreset.event;

import com.atc.springbootpasswordreset.service.EmailService;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class PasswordResetEmailListener {

	private final EmailService emailService;

	public PasswordResetEmailListener(EmailService emailService) {
		this.emailService = emailService;
	}

	@Async
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onPasswordResetRequested(PasswordResetRequestedEvent event) {
		emailService.sendPasswordResetEmail(event.email(), event.resetUrl());
	}

	// The notification is sent only after the password is committed to the DB; on rollback no email is sent.
	@Async
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onPasswordChanged(PasswordChangedEvent event) {
		emailService.sendPasswordChangedEmail(event.email());
	}
}
