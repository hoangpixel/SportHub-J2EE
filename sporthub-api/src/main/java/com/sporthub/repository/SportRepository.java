package com.sporthub.repository;

import com.sporthub.entity.Sport;
import com.sporthub.enums.SportStatus;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SportRepository extends JpaRepository<Sport, Long> {

    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select s from Sport s where s.id = :id")
    Optional<Sport> findLockedById(@org.springframework.data.repository.query.Param("id") Long id);

    Optional<Sport> findByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCase(String name);

    Page<Sport> findByNameContainingIgnoreCase(String name, Pageable pageable);

    Page<Sport> findByStatusAndNameContainingIgnoreCase(
            SportStatus status, String name, Pageable pageable);
}
