package com.atc.springbootpasswordreset.domain.entity;

import com.atc.springbootpasswordreset.util.EmailNormalizer;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;


@Entity
@Table(name = "users")
@Getter
@Setter
@ToString(exclude = "password")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "username")
    private String username;

    // Case-insensitive uniqueness comes from the users_email_lower_uq index (Liquibase changelog).
    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "password")
    private String password;

    // Emails are always stored normalized, so lookups with a normalized value find them.
    @PrePersist
    @PreUpdate
    private void normalizeEmail() {
        email = EmailNormalizer.normalize(email);
    }
}
