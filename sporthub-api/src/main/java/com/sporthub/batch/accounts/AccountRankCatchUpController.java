package com.sporthub.batch.accounts;

import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "sporthub.batch.enabled",
        havingValue = "true")
@RequestMapping("/api/admin/batch/ACCOUNT/rank-catch-up")
@PreAuthorize("hasAuthority('MANAGE_RANK_SEASONS')")
public class AccountRankCatchUpController {
    private final AccountRankCatchUp service;

    public AccountRankCatchUpController(AccountRankCatchUp service) {
        this.service = service;
    }

    public record Request(long userId) {}

    @PostMapping
    public Object initialize(Authentication auth, @RequestBody Request request) {
        if (request.userId() <= 0) throw new IllegalArgumentException("USER_REQUIRED");
        return service.initialize(auth.getName(), request.userId());
    }
}
