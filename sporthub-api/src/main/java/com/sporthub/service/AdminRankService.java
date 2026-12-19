package com.sporthub.service;

import com.sporthub.constant.Permissions;
import com.sporthub.dto.response.AdminRankResponse;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.AdminRankRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
public class AdminRankService {
    private static final Set<String> TIERS =
            Set.of(
                    "IRON",
                    "BRONZE",
                    "SILVER",
                    "GOLD",
                    "PLATINUM",
                    "EMERALD",
                    "DIAMOND",
                    "MASTER",
                    "GRANDMASTER",
                    "CHALLENGER");
    private final AdminRankRepository ranks;
    @PersistenceContext private EntityManager em;

    public AdminRankService(AdminRankRepository ranks) {
        this.ranks = ranks;
    }

    public Page<AdminRankResponse> list(
            long actor, String keyword, Long sportId, String tier, int page, int size) {
        authorize(actor);
        if (page < 0
                || page > 10000
                || size < 1
                || size > 50
                || (sportId != null && sportId <= 0)
                || (tier != null && !TIERS.contains(tier)))
            throw new IllegalArgumentException("INVALID_RANK_FILTER");
        String value = keyword == null ? "" : keyword.strip();
        if (value.length() > 100 || value.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("INVALID_RANK_SEARCH");

        String pattern =
                value.isEmpty()
                        ? null
                        : value.toLowerCase(Locale.ROOT)
                                        .replace("!", "!!")
                                        .replace("%", "!%")
                                        .replace("_", "!_")
                                + "%";
        return ranks.search(
                pattern,
                sportId,
                tier,
                PageRequest.of(
                        page,
                        size,
                        Sort.by(Sort.Order.desc("ratingPoints"), Sort.Order.asc("id"))));
    }

    public AdminRankResponse detail(long actor, long id) {
        authorize(actor);
        if (id <= 0) throw new IllegalArgumentException("INVALID_RANK_ID");
        return ranks.detail(id).orElseThrow(() -> new ResourceNotFoundException("Rank not found"));
    }

    private void authorize(long actor) {

        if (actor <= 0
                || em.createNativeQuery(
                                """
                SELECT p.id FROM users u JOIN user_roles ur ON ur.user_id=u.id
                JOIN role_permissions rp ON rp.role_id=ur.role_id
                JOIN permissions p ON p.id=rp.permission_id
                WHERE u.id=:actor AND BINARY u.status='ACTIVE' AND BINARY p.code=:code
                """)
                        .setParameter("actor", actor)
                        .setParameter("code", Permissions.VIEW_USER_SPORT_RANKS)
                        .setMaxResults(1)
                        .getResultList()
                        .isEmpty()) throw new SecurityException("Rank read grant required");
    }
}
