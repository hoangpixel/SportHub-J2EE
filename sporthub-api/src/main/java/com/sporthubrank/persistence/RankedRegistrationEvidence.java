package com.sporthubrank.persistence;

import com.sporthub.dto.request.RankedRegistrationApprovalRequest;
import com.sporthub.dto.request.RankedRegistrationCommandRequest;
import com.sporthub.exception.ConflictException;
import com.sporthub.service.EloPolicy;
import jakarta.persistence.*;
import java.time.*;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;

final class RankedRegistrationEvidence {
    private static final String INCOMPLETE = "REGISTRATION_RECEIPT_INCOMPLETE";
    private final EntityManager em;

    RankedRegistrationEvidence(EntityManager em) {
        this.em = Objects.requireNonNull(em);
    }

    record StoredMember(
            long id,
            long user,
            long membership,
            long generation,
            int rating,
            String tier,
            Instant time) {}

    record Capture(
            TournamentRosterCaptureEntity header,
            TournamentRegistrationAuditEntity audit,
            List<StoredMember> members,
            TournamentRegistrationAuditEntity approval) {}

    Capture readCapture(RankedRegistrationEntryEntity entry, long sport) {
        boolean approved =
                Objects.equals(entry.getRegistrationVersion(), 2L)
                        && "APPROVED".equals(entry.getRegistrationStatus());
        require(
                approved
                        || (Objects.equals(entry.getRegistrationVersion(), 1L)
                                && "PENDING".equals(entry.getRegistrationStatus())),
                "REGISTRATION_HISTORY_UNSUPPORTED_OR_CORRUPT");
        var h =
                em.find(
                        TournamentRosterCaptureEntity.class,
                        entry.getId(),
                        LockModeType.PESSIMISTIC_WRITE);
        require(h != null, INCOMPLETE);
        em.refresh(h, LockModeType.PESSIMISTIC_WRITE);
        require(
                h.getEntryId() == entry.getId()
                        && h.getTournamentId() == entry.getTournamentId()
                        && h.getTeamId() == entry.getTeamId()
                        && h.getSportId() == sport
                        && h.getSubmittedBy() > 0
                        && "FROZEN".equals(h.getCaptureState())
                        && micros(h.getSubmittedAt())
                        && h.getSubmittedAt().equals(h.getFrozenAt())
                        && h.getSubmittedAt().equals(entry.getRegisteredAt()),
                INCOMPLETE);
        var members = readMembers(h);
        var audits =
                em.createQuery(
                                "select a from TournamentRegistrationAuditEntity a where a.entryId=:entry order by a.newVersion",
                                TournamentRegistrationAuditEntity.class)
                        .setParameter("entry", entry.getId())
                        .getResultList();
        require(audits.size() == (approved ? 2 : 1), "REGISTRATION_HISTORY_UNSUPPORTED_OR_CORRUPT");
        var a = audits.getFirst();
        require(
                a.getId() != null
                        && a.getId() > 0
                        && a.getEntryId() == h.getEntryId()
                        && a.getTournamentId() == h.getTournamentId()
                        && a.getTeamId() == h.getTeamId()
                        && a.getActorId() == h.getSubmittedBy()
                        && "SUBMIT".equals(a.getEvent())
                        && a.getExpectedVersion() == 0
                        && a.getNewVersion() == 1
                        && a.getPreviousStatus() == null
                        && "PENDING".equals(a.getNewStatus())
                        && a.getReason() == null
                        && h.getSubmittedAt().equals(a.getOccurredAt()),
                INCOMPLETE);
        RankedRegistrationCommandRequest original;
        try {
            original =
                    new RankedRegistrationCommandRequest(
                            a.getCommandId(),
                            h.getTeamId(),
                            members.stream().map(StoredMember::user).toList());
        } catch (IllegalArgumentException corrupt) {
            throw new ConflictException(INCOMPLETE);
        }
        require(
                JpaTournamentRegistrationWriter.fingerprint(
                                original, h.getTournamentId(), a.getActorId(), sport)
                        .equals(a.getCommandFingerprint()),
                INCOMPLETE);
        var capture = new Capture(h, a, members, approved ? audits.get(1) : null);
        if (approved) validateApproval(capture);
        return capture;
    }

    @SuppressWarnings("unchecked")
    List<StoredMember> readMembers(TournamentRosterCaptureEntity h) {
        var rows =
                em.createNativeQuery(
                                "SELECT id,tournament_team_id,tournament_id,team_id,user_id,team_member_id,membership_generation,rating_points_snapshot,rank_tier_snapshot,"
                                        + "DATE_FORMAT(registered_at,'%Y-%m-%d %H:%i:%s.%f') FROM tournament_team_members WHERE tournament_team_id=:entry ORDER BY user_id")
                        .setParameter("entry", h.getEntryId())
                        .getResultList();
        require(h.getExpectedCount() > 0 && rows.size() == h.getExpectedCount(), INCOMPLETE);
        var result = new ArrayList<StoredMember>();
        var ids = new HashSet<Long>();
        var users = new HashSet<Long>();
        var memberships = new HashSet<Long>();
        for (Object raw : rows) {
            require(raw instanceof Object[] && ((Object[]) raw).length == 10, INCOMPLETE);
            Object[] row = (Object[]) raw;
            for (int i = 0; i < 8; i++) require(row[i] instanceof Number, INCOMPLETE);
            long id = ((Number) row[0]).longValue(),
                    entry = ((Number) row[1]).longValue(),
                    tournament = ((Number) row[2]).longValue(),
                    team = ((Number) row[3]).longValue(),
                    user = ((Number) row[4]).longValue(),
                    member = ((Number) row[5]).longValue(),
                    generation = ((Number) row[6]).longValue();
            long rating = ((Number) row[7]).longValue();
            require(
                    id > 0
                            && ids.add(id)
                            && entry == h.getEntryId()
                            && tournament == h.getTournamentId()
                            && team == h.getTeamId()
                            && user > 0
                            && users.add(user)
                            && member > 0
                            && memberships.add(member)
                            && generation > 0
                            && rating >= Integer.MIN_VALUE
                            && rating <= Integer.MAX_VALUE
                            && row[8] instanceof String
                            && EloPolicy.tier((int) rating).equals(row[8])
                            && row[9] instanceof String,
                    INCOMPLETE);
            Instant at;
            try {
                at =
                        LocalDateTime.parse(((String) row[9]).replace(' ', 'T'))
                                .toInstant(ZoneOffset.UTC);
            } catch (java.time.format.DateTimeParseException bad) {
                throw new ConflictException(INCOMPLETE);
            }
            require(micros(at) && at.equals(h.getSubmittedAt()), INCOMPLETE);
            result.add(
                    new StoredMember(
                            id, user, member, generation, (int) rating, (String) row[8], at));
        }
        result.sort(Comparator.comparingLong(StoredMember::user));
        return List.copyOf(result);
    }

    static String approvalFingerprint(
            RankedRegistrationApprovalRequest c, long actor, Capture capture) {
        var h = capture.header();
        var submit = capture.audit();
        return SeasonFingerprint.hash(
                List.of(
                        "JAVA_RANKED_REGISTRATION_APPROVE_V1",
                        "APPROVE",
                        actor,
                        h.getTournamentId(),
                        h.getEntryId(),
                        h.getTeamId(),
                        h.getSportId(),
                        c.expectedVersion(),
                        submit.getId(),
                        submit.getCommandFingerprint(),
                        captureFingerprint(capture)));
    }

    static String captureFingerprint(Capture c) {
        var h = c.header();
        var fields =
                new ArrayList<Object>(
                        List.of(
                                "JAVA_RANKED_REGISTRATION_CAPTURE_V1",
                                h.getEntryId(),
                                h.getTournamentId(),
                                h.getTeamId(),
                                h.getSportId(),
                                h.getSubmittedBy(),
                                utc(h.getSubmittedAt()),
                                utc(h.getFrozenAt()),
                                h.getExpectedCount()));

        for (var m : c.members())
            fields.addAll(
                    List.of(
                            m.id(),
                            m.user(),
                            m.membership(),
                            m.generation(),
                            m.rating(),
                            m.tier(),
                            utc(m.time())));
        return SeasonFingerprint.hash(fields);
    }

    static void validateApproval(Capture c) {
        var a = c.approval();
        var h = c.header();
        var submit = c.audit();
        require(
                a != null
                        && a.getId() != null
                        && a.getId() > 0
                        && !a.getId().equals(submit.getId())
                        && a.getEntryId() == h.getEntryId()
                        && a.getTournamentId() == h.getTournamentId()
                        && a.getTeamId() == h.getTeamId()
                        && a.getActorId() > 0
                        && "APPROVE".equals(a.getEvent())
                        && a.getExpectedVersion() == 1
                        && a.getNewVersion() == 2
                        && "PENDING".equals(a.getPreviousStatus())
                        && "APPROVED".equals(a.getNewStatus())
                        && a.getReason() == null
                        && micros(a.getOccurredAt())
                        && !a.getOccurredAt().isBefore(h.getSubmittedAt())
                        && RankedRegistrationApprovalRequest.canonicalUuid(a.getCommandId())
                        && !a.getCommandId().equals(submit.getCommandId()),
                "REGISTRATION_HISTORY_UNSUPPORTED_OR_CORRUPT");
        require(
                approvalFingerprint(
                                new RankedRegistrationApprovalRequest(
                                        a.getCommandId(), a.getExpectedVersion()),
                                a.getActorId(),
                                c)
                        .equals(a.getCommandFingerprint()),
                "REGISTRATION_HISTORY_UNSUPPORTED_OR_CORRUPT");
    }

    static String utc(Instant time) {
        return new DateTimeFormatterBuilder().appendInstant(6).toFormatter().format(time);
    }

    private static boolean micros(Instant t) {
        return t != null && t.getNano() % 1000 == 0;
    }

    private static void require(boolean ok, String code) {
        if (!ok) throw new ConflictException(code);
    }
}
