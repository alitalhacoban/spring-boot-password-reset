package com.atc.springbootpasswordreset.service;

import com.atc.springbootpasswordreset.domain.entity.PasswordResetToken;
import com.atc.springbootpasswordreset.domain.entity.User;
import com.atc.springbootpasswordreset.event.AfterCommitEventPublisher;
import com.atc.springbootpasswordreset.event.PasswordChangedEvent;
import com.atc.springbootpasswordreset.event.PasswordResetRequestedEvent;
import com.atc.springbootpasswordreset.exception.InvalidPasswordException;
import com.atc.springbootpasswordreset.exception.InvalidResetTokenException;
import com.atc.springbootpasswordreset.repository.PasswordResetRepository;
import com.atc.springbootpasswordreset.repository.UserRepository;
import com.atc.springbootpasswordreset.util.EmailNormalizer;
import com.atc.springbootpasswordreset.util.ResetTokenUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Service
public class PasswordResetService {

    // BCrypt accepts at most 72 bytes; the encoder throws IllegalArgumentException for longer input.
    private static final int BCRYPT_MAX_BYTES = 72;

    private final PasswordResetRepository passwordResetRepository;
    private final UserRepository userRepository;
    private final String resetBaseUrl;
    private final Duration tokenTtl;
    private final Clock clock;
    private final AfterCommitEventPublisher eventPublisher;
    private final PasswordEncoder passwordEncoder;
    private final Duration cooldown;
    private final int maxPerHour;

    public PasswordResetService(PasswordResetRepository passwordResetRepository,
                                UserRepository userRepository,
                                @Value("${app.password-reset.base-url}") String resetBaseUrl,
                                @Value("${app.password-reset.token-ttl:15m}") Duration tokenTtl,
                                Clock clock,
                                AfterCommitEventPublisher eventPublisher,
                                PasswordEncoder passwordEncoder,
                                @Value("${app.password-reset.cooldown:60s}") Duration cooldown,
                                @Value("${app.password-reset.max-per-hour:5}") int maxPerHour) {
        this.passwordResetRepository = passwordResetRepository;
        this.userRepository = userRepository;
        this.resetBaseUrl = resetBaseUrl;
        this.tokenTtl = tokenTtl;
        this.clock = clock;
        this.eventPublisher = eventPublisher;
        this.passwordEncoder = passwordEncoder;
        this.cooldown = cooldown;
        this.maxPerHour = maxPerHour;
    }

    @Transactional
    public void requestPasswordReset(String email){

        // The user row is locked, so concurrent requests for the same user are processed one at a time.
        Optional<User> userOPT = userRepository.findWithLockByEmail(EmailNormalizer.normalize(email));

        if (userOPT.isEmpty()) return;

        User user = userOPT.get();
        Instant now = Instant.now(clock);


        if (isRateLimited(user.getId(), now)) return;

        // Before creating a new token, close the user's older tokens that are still valid.
        passwordResetRepository.invalidateActiveTokens(user.getId(), now);

        String rawToken = ResetTokenUtil.generateRawToken();
        String tokenHash = ResetTokenUtil.sha256Hex(rawToken);

        String resetUrl = UriComponentsBuilder.fromUriString(resetBaseUrl)
                .queryParam("token", rawToken)
                .build()
                .toUriString();

        PasswordResetToken passwordResetToken = new PasswordResetToken();
        passwordResetToken.setTokenHash(tokenHash);
        passwordResetToken.setUser(user);
        passwordResetToken.setCreatedAt(now);
        passwordResetToken.setExpiresAt(now.plus(tokenTtl));

        passwordResetRepository.save(passwordResetToken);

        // The email is sent after commit, asynchronously, by PasswordResetEmailListener.
        eventPublisher.publish(new PasswordResetRequestedEvent(user.getEmail(), resetUrl));

    }

    // Runs under the user row lock, so concurrent requests for the same user cannot both pass.
    private boolean isRateLimited(Long userId, Instant now) {
        boolean inCooldown = passwordResetRepository.findLatestCreatedAt(userId)
                .map(latest -> latest.isAfter(now.minus(cooldown)))
                .orElse(false);
        return inCooldown
                || passwordResetRepository.countByUserIdAndCreatedAtAfter(userId, now.minus(Duration.ofHours(1))) >= maxPerHour;
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {

        // @Size on the DTO counts characters, but BCrypt's limit is in bytes.
        if (newPassword.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new InvalidPasswordException("Password is too long.");
        }

        Instant now = Instant.now(clock);

        // The row is locked: of two concurrent requests with the same token, only one can succeed.
        PasswordResetToken token = passwordResetRepository
                .findWithLockByTokenHash(ResetTokenUtil.sha256Hex(rawToken))
                .orElseThrow(InvalidResetTokenException::new);

        // Used and expired tokens get the same error (and so does a token that was not found).
        if (token.getUsedAt() != null || !token.getExpiresAt().isAfter(now)) {
            throw new InvalidResetTokenException();
        }

        User user = token.getUser();
        String email = user.getEmail();

        user.setPassword(passwordEncoder.encode(newPassword));
        token.setUsedAt(now);


        passwordResetRepository.invalidateActiveTokens(user.getId(), now);

        eventPublisher.publish(new PasswordChangedEvent(email));
    }
}
