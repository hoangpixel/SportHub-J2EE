package com.sporthub.repository;

import com.sporthub.entity.Team;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TeamRepository extends JpaRepository<Team, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select team from Team team where team.id = :id")
    Optional<Team> lockForRegistration(@Param("id") Long id);

    List<Team> findByOwnerUser_IdOrderByNameAsc(Long userId);

    boolean existsByNameIgnoreCaseAndSport_Id(String name, Long sportId);
}
