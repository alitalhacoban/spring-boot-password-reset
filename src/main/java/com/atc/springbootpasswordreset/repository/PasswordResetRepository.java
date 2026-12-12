package com.atc.springbootpasswordreset.repository;

import com.atc.springbootpasswordreset.domain.entity.PasswordResetToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface PasswordResetRepository extends JpaRepository<PasswordResetToken, Long> {


    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<PasswordResetToken> findWithLockByTokenHash(String tokenHash);

    long countByUserIdAndCreatedAtAfter(Long userId, Instant since);

    @Query("select max(t.createdAt) from PasswordResetToken t where t.user.id = :userId")
    Optional<Instant> findLatestCreatedAt(@Param("userId") Long userId);

    @Modifying
    @Query("delete from PasswordResetToken t where t.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PasswordResetToken t
               set t.usedAt = :now
             where t.user.id = :userId
               and t.usedAt is null
               and t.expiresAt > :now
            """)
    int invalidateActiveTokens(@Param("userId") Long userId, @Param("now") Instant now);
}
