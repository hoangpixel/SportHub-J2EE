package com.sporthub.registration;

import com.sporthub.entity.Tournament;
import com.sporthub.entity.TournamentTeam;
import java.util.List;

public interface TournamentRegistrationPolicy {
    Rules rulesFor(Tournament tournament);

    void validateSubmission(
            Tournament tournament, List<RankSnapshotProvider.MemberRank> roster, Counts counts);

    void validateApproval(Tournament tournament, TournamentTeam registration, Counts counts);

    boolean mayReview(Tournament tournament, Long reviewerUserId);

    record Rules(Long tournamentId, Long sportId, int minPlayers, int maxPlayers, String version) {}

    record Counts(long pending, long approved) {}
}
