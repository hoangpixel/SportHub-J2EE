package com.sporthub.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import com.sporthubrank.persistence.JpaTeamMembershipWriter.Command;
import java.util.UUID;

/** Transport contract only: not a controller, bean, authorization check or runtime approval.
 * Operation and scope must come from the future server route; actor comes only from security.
 * Preserve reason bytes and zero preconditions for exact-command retry semantics.
 */
public record TeamMembershipCommandRequest(String commandId, Long invitationGeneration,
        Long expectedVersion, String reason) {
    public TeamMembershipCommandRequest {
        if (commandId == null) throw invalid();
        try {
            if (!UUID.fromString(commandId).toString().equals(commandId)) throw invalid();
        } catch (IllegalArgumentException failure) {
            throw invalid();
        }
        if (invitationGeneration == null || invitationGeneration < 0 || expectedVersion == null || expectedVersion < 0)
            throw invalid();
        if (reason != null) {
            if (reason.codePointCount(0, reason.length()) > 500
                    || reason.codePoints().allMatch(ch -> Character.isWhitespace(ch) || Character.isSpaceChar(ch))) throw invalid();
            for (int i = 0; i < reason.length(); i++) {
                char unit = reason.charAt(i);
                if (Character.isHighSurrogate(unit)) {
                    if (i + 1 >= reason.length() || !Character.isLowSurrogate(reason.charAt(i + 1))) throw invalid();
                    i++;
                } else if (Character.isLowSurrogate(unit)) throw invalid();
            }
        }
    }

    /** Reject actor/owner/grant/operation injection even if Boot ignores unknown JSON fields. */
    @JsonAnySetter
    public void rejectUnknown(String field, Object ignored) {
        throw new IllegalArgumentException("UNEXPECTED_MEMBERSHIP_REQUEST_FIELD");
    }

    public Command toCommand(Operation operation, long teamId, long userId) {
        if (operation == null || teamId <= 0 || userId <= 0 || operation == Operation.REMOVE && reason == null)
            throw invalid();
        return new Command(commandId, operation, teamId, userId, invitationGeneration, expectedVersion, reason);
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("INVALID_MEMBERSHIP_COMMAND");
    }
}
