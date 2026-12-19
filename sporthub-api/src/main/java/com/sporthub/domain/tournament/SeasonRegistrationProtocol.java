package com.sporthub.domain.tournament;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

public final class SeasonRegistrationProtocol {
    public static final String VERSION = "SEASON_REGISTRATION_V2";

    private SeasonRegistrationProtocol() {}

    public record Command(
            String commandId,
            String operation,
            long targetId,
            long teamId,
            long expectedVersion,
            List<Long> memberUserIds,
            String reason) {
        public Command {
            if (commandId == null
                    || !commandId.matches(
                            "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
                    || operation == null
                    || !Set.of("SUBMIT", "AMEND", "APPROVE", "REJECT", "CLOSE_REGISTRATION")
                            .contains(operation)
                    || targetId <= 0
                    || teamId < 0
                    || expectedVersion < 0
                    || expectedVersion == Long.MAX_VALUE)
                throw new IllegalArgumentException("INVALID_WORKFLOW_COMMAND");
            memberUserIds = memberUserIds == null ? List.of() : List.copyOf(memberUserIds);
            if (memberUserIds.size() > 100
                    || memberUserIds.stream().anyMatch(v -> v == null || v <= 0)
                    || new HashSet<>(memberUserIds).size() != memberUserIds.size())
                throw new IllegalArgumentException("INVALID_NOMINATIONS");
            memberUserIds = memberUserIds.stream().sorted().toList();
            reason = reason == null ? null : reason.strip();
            if (Set.of("SUBMIT", "AMEND").contains(operation)) {
                if (memberUserIds.isEmpty() || reason != null)
                    throw new IllegalArgumentException("INVALID_NOMINATIONS");
            } else if (!memberUserIds.isEmpty())
                throw new IllegalArgumentException("REVIEW_CANNOT_REWRITE_ROSTER");
            if (operation.equals("SUBMIT") && (expectedVersion != 0 || teamId <= 0))
                throw new IllegalArgumentException("INVALID_SUBMISSION");
            if (!operation.equals("SUBMIT") && (expectedVersion <= 0 || teamId != 0))
                throw new IllegalArgumentException("EXPECTED_VERSION_REQUIRED");
            if (operation.equals("REJECT")) {
                if (reason == null
                        || reason.isBlank()
                        || reason.length() > 500
                        || reason.codePoints().anyMatch(Character::isISOControl))
                    throw new IllegalArgumentException("REJECTION_REASON_REQUIRED");
            } else if (reason != null) throw new IllegalArgumentException("UNEXPECTED_REASON");
        }

        public String fingerprint(long actor, long tournament, long sport, long season) {
            if (actor <= 0 || tournament <= 0 || sport <= 0 || season <= 0)
                throw new IllegalArgumentException("INVALID_AUTHORITY_SCOPE");
            var fields =
                    new ArrayList<Object>(
                            List.of(
                                    VERSION,
                                    operation,
                                    actor,
                                    tournament,
                                    sport,
                                    season,
                                    targetId,
                                    teamId,
                                    expectedVersion,
                                    memberUserIds.size()));
            fields.addAll(memberUserIds);
            fields.add(reason == null ? "" : reason);
            return digest(fields);
        }
    }

    public static String digest(List<?> values) {
        try {
            var md = MessageDigest.getInstance("SHA-256");
            for (Object v : values) {
                byte[] bytes = Objects.toString(v, "").getBytes(StandardCharsets.UTF_8);
                md.update(Integer.toString(bytes.length).getBytes(StandardCharsets.US_ASCII));
                md.update((byte) ':');
                md.update(bytes);
            }
            return HexFormat.of().withUpperCase().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public record Receipt(
            String protocol,
            String commandId,
            String operation,
            String fingerprint,
            String auditId,
            String registrationId,
            String tournamentId,
            String teamId,
            String seasonId,
            String previousStatus,
            String status,
            @JsonFormat(shape = JsonFormat.Shape.STRING) long expectedVersion,
            @JsonFormat(shape = JsonFormat.Shape.STRING) long version,
            @JsonFormat(shape = JsonFormat.Shape.STRING) long nominationVersion,
            Instant occurredAt,
            String reason,
            String rosterFingerprint,
            List<SeasonRegistrationPolicy.FrozenPlayer> frozenPlayers) {
        public Receipt {
            if (!VERSION.equals(protocol)
                    || auditId == null
                    || registrationId == null
                    || occurredAt == null)
                throw new IllegalArgumentException("DURABLE_RECEIPT_REQUIRED");
            frozenPlayers = List.copyOf(frozenPlayers);
        }
    }
}
