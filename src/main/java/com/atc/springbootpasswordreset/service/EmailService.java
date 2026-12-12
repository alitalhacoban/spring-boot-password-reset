package com.atc.springbootpasswordreset.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Slf4j
@Service
public class EmailService {

    private final JavaMailSender mailSender;
    private final String from;
    private final Duration tokenTtl;

    public EmailService(JavaMailSender mailSender,
                        @Value("${app.mail.from}") String from,
                        @Value("${app.password-reset.token-ttl:15m}") Duration tokenTtl) {
        this.mailSender = mailSender;
        this.from = from;
        this.tokenTtl = tokenTtl;
    }

    public void sendPasswordResetEmail(String to, String resetUrl) {
        send(to, "Password reset request", """
                Hello,

                We received a request to reset your password. Click the link below to set a new one:

                %s

                This link is valid for %d minutes. If you did not request a password reset, you can ignore this email.
                """.formatted(resetUrl, tokenTtl.toMinutes()));
    }

    public void sendPasswordChangedEmail(String to) {
        send(to, "Your password was changed", """
                Hello,

                The password for your account was just changed.

                If you made this change, you can ignore this email. If you did not, please reset your password
                immediately and contact support.
                """);
    }

    private void send(String to, String subject, String text) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);

        try {
            mailSender.send(message);
        } catch (MailException e) {
            log.error("Failed to send email with subject '{}'", subject, e);
        }
    }
}
