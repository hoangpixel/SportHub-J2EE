package com.sporthub.repository;

import com.sporthub.entity.SupportContactGrant;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupportContactGrantRepository extends JpaRepository<SupportContactGrant, Long> {
  java.util.List<SupportContactGrant> findByCustomer_Id(Long customerId);

  java.util.Optional<SupportContactGrant> findByOperator_IdAndCustomer_Id(
      Long operatorId, Long customerId);

  boolean existsByOperator_IdAndCustomer_Id(Long operatorId, Long customerId);
}
