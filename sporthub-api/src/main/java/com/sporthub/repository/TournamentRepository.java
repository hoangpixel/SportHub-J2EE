package com.sporthub.repository;

import com.sporthub.entity.Tournament;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface TournamentRepository extends JpaRepository<Tournament, Long> {
    @Query("select t.sport.id from Tournament t where t.id = :id")
    Optional<Long> findSportId(@Param("id") long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Tournament t where t.id = :id")
    Optional<Tournament> findForUpdate(@Param("id") long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select tournament from Tournament tournament where tournament.id = :id")
    Optional<Tournament> lockForRegistration(@Param("id") Long id);
}
