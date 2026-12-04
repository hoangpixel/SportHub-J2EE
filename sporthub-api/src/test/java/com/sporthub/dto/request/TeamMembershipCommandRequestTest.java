package com.sporthub.dto.request;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TeamMembershipCommandRequestTest {
    private static final String ID = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    private final ObjectMapper json =
            new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    @Test
    void allSixOperationsReuseWriterCommandAndPreserveExactRetryPayload() {
        var request = new TeamMembershipCommandRequest(ID, 3L, 7L, "  original reason  ");
        assertEquals(6, Operation.values().length);
        for (Operation operation : Operation.values()) {
            var command = request.toCommand(operation, 11, 22);
            assertEquals(ID, command.commandId());
            assertEquals(operation, command.operation());
            assertEquals(11, command.teamId());
            assertEquals(22, command.userId());
            assertEquals(3, command.invitationGeneration());
            assertEquals(7, command.expectedVersion());
            assertEquals("  original reason  ", command.reason());
            assertEquals(command, request.toCommand(operation, 11, 22));
        }
    }

    @Test
    void canonicalLowercaseUuidIsRequiredWithoutNormalization() {
        for (String id :
                List.of("", ID.toUpperCase(), " " + ID, ID + " ", "1-1-1-1-1", "not-a-uuid"))
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new TeamMembershipCommandRequest(id, 0L, 0L, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TeamMembershipCommandRequest(null, 0L, 0L, null));
    }

    @Test
    void missingAndNegativePreconditionsRejectButInitialZeroIsPreserved() throws Exception {
        for (Long invalid : new Long[] {null, -1L}) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new TeamMembershipCommandRequest(ID, invalid, 0L, null));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new TeamMembershipCommandRequest(ID, 0L, invalid, null));
        }
        var command =
                new TeamMembershipCommandRequest(ID, 0L, 0L, null)
                        .toCommand(Operation.INVITE, 1, 2);
        assertEquals(0, command.invitationGeneration());
        assertEquals(0, command.expectedVersion());
        assertThrows(
                JsonProcessingException.class,
                () ->
                        json.readValue(
                                "{\"commandId\":\"" + ID + "\"}",
                                TeamMembershipCommandRequest.class));
    }

    @Test
    void scopeAndRemoveReasonValidateWithoutDecidingBusinessTransitions() {
        var request = new TeamMembershipCommandRequest(ID, 0L, 0L, null);
        assertThrows(IllegalArgumentException.class, () -> request.toCommand(null, 1, 2));
        assertThrows(
                IllegalArgumentException.class, () -> request.toCommand(Operation.INVITE, 0, 2));
        assertThrows(
                IllegalArgumentException.class, () -> request.toCommand(Operation.INVITE, 1, -2));
        assertThrows(
                IllegalArgumentException.class, () -> request.toCommand(Operation.REMOVE, 1, 2));

        assertEquals(Operation.ACCEPT, request.toCommand(Operation.ACCEPT, 1, 2).operation());
    }

    @Test
    void reasonUsesWriterUnicodeCodePointLimitAndRejectsMalformedUtf16() {
        for (String invalid :
                List.of("", " \t\n", "\u00a0", "x".repeat(501), "\uD800", "\uDC00", "\uD800x"))
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new TeamMembershipCommandRequest(ID, 1L, 2L, invalid));
        String supplementary = "\uD83D\uDE00".repeat(500);
        assertEquals(
                supplementary,
                new TeamMembershipCommandRequest(ID, 1L, 2L, supplementary).reason());
    }

    @Test
    void bodyCannotSupplyActorOwnerGrantsOperationOrPathScopeEvenWithPermissiveMapper() {
        for (String field :
                List.of(
                        "actorUserId",
                        "ownerUserId",
                        "permissions",
                        "operation",
                        "teamId",
                        "userId")) {
            String input =
                    "{\"commandId\":\""
                            + ID
                            + "\",\"invitationGeneration\":0,\"expectedVersion\":0,\""
                            + field
                            + "\":123}";
            assertThrows(
                    JsonProcessingException.class,
                    () -> json.readValue(input, TeamMembershipCommandRequest.class));
        }
    }

    @Test
    void jsonRoundTripHasOnlyFourContractFieldsAndKeepsReasonUnchanged() throws Exception {
        var request = new TeamMembershipCommandRequest(ID, 1L, 2L, " unchanged \uD83D\uDE00 ");
        var tree = json.valueToTree(request);
        var fields = new java.util.HashSet<String>();
        tree.fieldNames().forEachRemaining(fields::add);
        assertEquals(
                Set.of("commandId", "invitationGeneration", "expectedVersion", "reason"), fields);
        assertEquals(
                request,
                json.readValue(
                        json.writeValueAsString(request), TeamMembershipCommandRequest.class));
    }
}
