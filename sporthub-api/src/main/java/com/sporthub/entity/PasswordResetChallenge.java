package com.sporthub.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
@Table(
        name = "password_reset_challenges",
        uniqueConstraints =
                @UniqueConstraint(name = "uk_password_reset_user", columnNames = "user_id"),
        indexes = @Index(name = "idx_password_reset_expiry", columnList = "expires_at"))
public class PasswordResetChallenge {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_password_reset_user"))
    private User user;

    @Column(nullable = false, length = 36)
    private String nonce;

    @Column(name = "email_mac", nullable = false, length = 64)
    private String emailMac;

    @Column(name = "otp_mac", length = 64)
    private String otpMac;

    @Column(name = "grant_hash", length = 64)
    private String grantHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "grant_expires_at")
    private Instant grantExpiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "credential_version", nullable = false)
    private long credentialVersion;

    @Column(nullable = false, length = 12)
    private String state;
}
