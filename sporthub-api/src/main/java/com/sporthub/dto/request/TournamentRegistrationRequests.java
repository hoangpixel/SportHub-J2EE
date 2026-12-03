package com.sporthub.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import java.util.*;

/** Initial transport only. Accepted-command identity/hash/retry protocol is still unresolved;
 * these requests must not be connected to a writer until that contract is separately reviewed.
 */
public final class TournamentRegistrationRequests {
    private TournamentRegistrationRequests() {}
    public record Submit(Long teamId, List<Long> memberUserIds) {
        public Submit {
            if (teamId == null || teamId <= 0 || memberUserIds == null || memberUserIds.isEmpty()
                    || memberUserIds.stream().anyMatch(id -> id == null || id <= 0)
                    || new HashSet<>(memberUserIds).size() != memberUserIds.size()) throw invalid();
            memberUserIds = List.copyOf(memberUserIds);
        }
        @JsonAnySetter public void rejectUnknown(String field, Object ignored) { throw invalid(); }
    }
    public record Approve(Long expectedVersion) {
        public Approve { if (expectedVersion == null || expectedVersion <= 0 || expectedVersion == Long.MAX_VALUE) throw invalid(); }
        @JsonAnySetter public void rejectUnknown(String field, Object ignored) { throw invalid(); }
    }
    private static IllegalArgumentException invalid() { return new IllegalArgumentException("INVALID_TOURNAMENT_REGISTRATION_COMMAND"); }
}
