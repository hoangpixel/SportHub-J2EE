package com.sporthub.batch.accounts;

import com.sporthub.batch.shared.*;
import com.sporthub.repository.UserRepository;
import com.sporthub.service.AuthService;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "sporthub.batch.enabled",
        havingValue = "true")
public class AccountRankCatchUp {
    private final BatchAccess access;
    private final UserRepository users;
    private final com.sporthub.service.AccountRankInitialization ranks;
    private final BatchLineageGate gate;

    public AccountRankCatchUp(
            BatchAccess access,
            UserRepository users,
            com.sporthub.service.AccountRankInitialization ranks,
            BatchLineageGate gate) {
        this.access = access;
        this.users = users;
        this.ranks = ranks;
        this.gate = gate;
    }

    @org.springframework.transaction.annotation.Transactional(
            isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Object initialize(String actor, long userId) {
        access.require(actor, "MANAGE_RANK_SEASONS");
        gate.requireReady();
        var scope = ranks.prepare();
        var user =
                users.findLockedById(userId)
                        .orElseThrow(
                                () ->
                                        new org.springframework.web.server.ResponseStatusException(
                                                org.springframework.http.HttpStatus.NOT_FOUND));
        if (user.getStatus() != com.sporthub.enums.UserStatus.ACTIVE
                || user.getUserRoles().isEmpty()
                || user.getUserRoles().stream()
                        .anyMatch(r -> !"USER".equals(r.getRole().getName())))
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "ACTIVE_USER_ROLE_REQUIRED");
        scope.initialize(user);
        return Map.of("deferredSportIds", scope.deferredSportIds());
    }
}
