package com.sporthub.repository;

import com.sporthub.entity.Court;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BookingCourtRepository extends JpaRepository<Court, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Court c where c.id = :courtId")
    Optional<Court> lockById(@Param("courtId") Long courtId);
}
