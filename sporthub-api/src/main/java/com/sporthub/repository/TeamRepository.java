package com.sporthub.repository;

import com.sporthub.entity.Team;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface TeamRepository extends JpaRepository<Team, Long> {
    @Query(value = "select t from Team t join fetch t.sport join fetch t.ownerUser u left join fetch u.profile where t.ownerUser.id=:actor",
        countQuery = "select count(t) from Team t where t.ownerUser.id=:actor")
    Page<Team> findOwned(@Param("actor") long actor, Pageable pageable);
    @Query("select t from Team t join fetch t.sport join fetch t.ownerUser u left join fetch u.profile where t.id=:id")
    Optional<Team> findDetailed(@Param("id") long id);
    @Query("select t.sport.id from Team t where t.id=:id")
    Optional<Long> findSportId(@Param("id") long id);
}
