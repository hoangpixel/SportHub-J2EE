package com.sporthub.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Pseudonymous HMAC key, shared by all application instances using this database/key. */
@Entity @Getter @Setter
@Table(name="password_reset_rate_buckets",indexes=@Index(name="idx_password_reset_rate_window",columnList="window_start"))
public class PasswordResetRateBucket {
    @Id @Column(name="bucket_key",length=64) private String bucketKey;
    @Column(name="window_start",nullable=false) private Instant windowStart;
    @Column(name="next_request_at") private Instant nextRequestAt;
    @Column(name="request_count",nullable=false) private int requestCount;
    @Column(name="verify_count",nullable=false) private int verifyCount;
    @Column(name="reset_count",nullable=false) private int resetCount;
}
