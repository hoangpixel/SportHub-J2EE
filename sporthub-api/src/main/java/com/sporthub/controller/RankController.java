package com.sporthub.controller;

import com.sporthub.dto.response.RankSummaryDto;
import com.sporthub.service.RankService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/ranks") @RequiredArgsConstructor
public class RankController {
    private final RankService ranks;
    @GetMapping("/me")
    public RankSummaryDto me(Authentication auth, @RequestParam Long sportId) {
        return ranks.getMyRank(auth.getName(), sportId);
    }
    @GetMapping("/leaderboard")
    public Page<RankSummaryDto> leaderboard(@RequestParam Long sportId,
        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ranks.leaderboard(sportId, page, size);
    }
}
