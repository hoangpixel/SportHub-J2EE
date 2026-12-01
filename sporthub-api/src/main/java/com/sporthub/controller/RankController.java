package com.sporthub.controller;

import com.sporthub.dto.response.RankSummaryDto;
import com.sporthub.service.RankService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

// Match .NET checkpoint 5e9a1c6c: public user/leaderboard reads, authenticated /me.
@RestController @RequestMapping({"/api/ranks", "/api/user-sport-ranks"}) @RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class RankController {
    private final RankService ranks;
    @GetMapping(value = "/me", params = "sportId")
    public RankSummaryDto me(Authentication auth, @RequestParam Long sportId) {
        return ranks.getMyRank(auth.getName(), sportId);
    }
    @GetMapping(value = "/me", params = "!sportId")
    public List<RankSummaryDto> mine(Authentication auth) {
        return ranks.getMyRanks(auth.getName());
    }
    @GetMapping("/me/{sportId}")
    public RankSummaryDto mySport(Authentication auth, @PathVariable Long sportId) {
        return ranks.getMyRank(auth.getName(), sportId);
    }
    @GetMapping("/users/{userId}")
    @PreAuthorize("permitAll()")
    public List<RankSummaryDto> userRanks(@PathVariable Long userId) {
        return ranks.getUserRanks(userId);
    }
    @GetMapping("/users/{userId}/sports/{sportId}")
    @PreAuthorize("permitAll()")
    public RankSummaryDto userSport(@PathVariable Long userId, @PathVariable Long sportId) {
        return ranks.getRank(userId, sportId);
    }
    @GetMapping("/leaderboard")
    @PreAuthorize("permitAll()")
    public Page<RankSummaryDto> leaderboard(@RequestParam Long sportId,
        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ranks.leaderboard(sportId, page, size);
    }
    @GetMapping("/sports/{sportId}/leaderboard")
    @PreAuthorize("permitAll()")
    public Page<RankSummaryDto> sportLeaderboard(@PathVariable Long sportId,
        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ranks.leaderboard(sportId, page, size);
    }
}
