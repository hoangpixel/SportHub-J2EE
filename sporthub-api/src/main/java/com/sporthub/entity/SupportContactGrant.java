package com.sporthub.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.*;

@Entity
@Table(
    name = "support_contact_grants",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_support_contact",
            columnNames = {"operator_id", "customer_id"}))
@Getter
@Setter
@NoArgsConstructor
public class SupportContactGrant {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "operator_id", nullable = false)
  private User operator;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "customer_id", nullable = false)
  private User customer;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "granted_by", nullable = false)
  private User grantedBy;

  @Column(nullable = false, length = 500)
  private String reason;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "venue_id")
  private Venue venue;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "tournament_id")
  private Tournament tournament;

  @PrePersist
  void created() {
    createdAt = LocalDateTime.now();
  }
}
