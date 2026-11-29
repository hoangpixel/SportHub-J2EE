package com.sporthub.repository;

import com.sporthub.entity.TeamMember;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TeamMemberRepository extends JpaRepository<TeamMember, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select member from TeamMember member join fetch member.user where member.team.id = :teamId order by member.id")
    List<TeamMember> lockRoster(@Param("teamId") Long teamId);

    List<TeamMember> findByTeam_IdOrderByJoinedAtAsc(Long teamId);

    List<TeamMember> findByUser_IdOrderByTeam_NameAsc(Long userId);

    Optional<TeamMember> findByTeam_IdAndUser_Id(Long teamId, Long userId);

    boolean existsByTeam_IdAndUser_Id(Long teamId, Long userId);

    long countByTeam_Id(Long teamId);

    void deleteByTeam_IdAndUser_Id(Long teamId, Long userId);
}
