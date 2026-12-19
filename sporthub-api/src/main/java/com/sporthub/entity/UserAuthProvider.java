package com.sporthub.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.*;

@Entity
@Table(
        name = "user_auth_providers",
        uniqueConstraints = {
            @UniqueConstraint(
                    name = "uk_auth_provider_subject",
                    columnNames = {"provider", "provider_subject"}),
            @UniqueConstraint(
                    name = "uk_auth_user_provider",
                    columnNames = {"user_id", "provider"})
        })
@Getter
@Setter
@NoArgsConstructor
public class UserAuthProvider {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 20)
    private String provider;

    @Column(name = "provider_subject", nullable = false, length = 255)
    private String providerSubject;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
