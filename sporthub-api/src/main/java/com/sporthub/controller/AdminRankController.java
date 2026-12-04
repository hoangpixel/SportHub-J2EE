package com.sporthub.controller;

import com.sporthub.dto.response.AdminRankResponse;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.AdminRankService;
import org.springframework.data.domain.Page;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/user-sport-ranks")
public class AdminRankController {
    private final AdminRankService ranks;

    public AdminRankController(AdminRankService ranks) {
        this.ranks = ranks;
    }

    @GetMapping
    public Page<AdminRankResponse> list(
            Authentication auth,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) Long sportId,
            @RequestParam(required = false) String tier,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ranks.list(actor(auth), keyword, sportId, tier, page, size);
    }

    @GetMapping("/{id}")
    public AdminRankResponse detail(Authentication auth, @PathVariable long id) {
        return ranks.detail(actor(auth), id);
    }

    private static long actor(Authentication auth) {
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails user)
                || !user.isEnabled()
                || user.getId() == null
                || user.getId() <= 0)
            throw new BadCredentialsException("RANK_AUTHENTICATION_REQUIRED");
        return user.getId();
    }
}
