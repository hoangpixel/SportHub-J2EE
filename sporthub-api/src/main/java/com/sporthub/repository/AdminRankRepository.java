package com.sporthub.repository;

import com.sporthub.entity.UserSportRank;
import com.sporthub.dto.response.AdminRankResponse;
import java.util.Optional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Scalar DTO projection: no entity serialization or per-row lazy loads, no write API. */
public interface AdminRankRepository extends Repository<UserSportRank, Long> {
    String PROJECTION = """
        select new com.sporthub.dto.response.AdminRankResponse(
            r.id, u.id, u.username, u.email, p.fullName, s.id, s.name,
            r.ratingPoints, r.rankTier, r.rankedMatches, r.wins, r.losses, r.draws,
            r.createdAt, r.updatedAt)
        from UserSportRank r join r.user u join r.sport s left join u.profile p
        """;
    // V1 uses utf8mb4_0900_ai_ci: preserve case-insensitive prefix search without wrapping indexed columns.
    String FILTER = """
        where (:sportId is null or s.id = :sportId)
          and (:tier is null or r.rankTier = :tier)
          and (:pattern is null or u.username like :pattern escape '!'
               or u.email like :pattern escape '!')
        """;
    @Query(value = PROJECTION + FILTER,
           countQuery = "select count(r) from UserSportRank r join r.user u join r.sport s " + FILTER)
    Page<AdminRankResponse> search(@Param("pattern") String pattern,
            @Param("sportId") Long sportId, @Param("tier") String tier, Pageable page);

    @Query(PROJECTION + " where r.id = :id")
    Optional<AdminRankResponse> detail(@Param("id") long id);
}
