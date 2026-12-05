package com.sporthubrank.persistence;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;

import com.sporthub.domain.ranking.RankCreationCore;
import com.sporthub.domain.ranking.SeasonAuthorizationPort.Grant;
import com.sporthub.entity.UserSportRank;
import com.sporthub.enums.SportStatus;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.*;
import com.sporthub.service.AccountRankInitialization;
import com.sporthub.service.MatchLifecycleService;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

public class SportRankBackfill {
    private final EntityManager em;
    private final JpaTransactionManager manager;
    private final SportRepository sports;
    private final UserRepository users;
    private final UserSportRankRepository ranks;
    private final ObjectProvider<RankSeasonJpaRepository> seasons;
    private final ObjectProvider<UserSeasonEnrollmentJpaRepository> enrollments;
    private final ObjectProvider<AccountSeasonEnrollment> participant;
    private final ObjectProvider<SeasonWorkflowV2> workflow;
    private final Clock clock = Clock.systemUTC();

    public SportRankBackfill(MatchLifecycleService matches, JpaTransactionManager manager,
            SportRepository sports, UserRepository users, UserSportRankRepository ranks,
            ObjectProvider<RankSeasonJpaRepository> seasons,
            ObjectProvider<UserSeasonEnrollmentJpaRepository> enrollments,
            ObjectProvider<AccountSeasonEnrollment> participant, ObjectProvider<SeasonWorkflowV2> workflow) {
        this.em = matches.seasonPersistenceContext();
        this.manager = manager;
        this.sports = sports;
        this.users = users;
        this.ranks = ranks;
        this.seasons = seasons;
        this.enrollments = enrollments;
        this.participant = participant;
        this.workflow = workflow;
    }

    public record SeasonView(String id, String status, int version, Instant startAt, Instant endAt,
            Instant activatedAt) {}
    public record Preview(String sportId, String sportName, String sportStatus, SeasonView season,
            int eligible, int alreadyRanked, int missingRanks, int ineligible, int conflicts,
            int plannedRanks, int plannedEnrollments, boolean canApply, String reason, String fingerprint) {}
    public record Result(int createdRanks, int createdEnrollments, int alreadyRanked, int skipped,
            int conflicts, int failed) {}
    private record Account(UserStatus status, List<String> roles) {}
    private record Plan(Preview preview, Optional<Season> active, List<Long> missing) {}
    record Window(Season displayed, Optional<Season> active, String reason) {}

    public Preview preview(long actor, long sportId) {
        requireReady();
        new SeasonCommandAuthorization(em, manager).require(actor, Grant.MANAGE_RANK_SEASONS);
        var tx = new TransactionTemplate(manager);
        tx.setReadOnly(true);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        return tx.execute(status -> {
            var sport = sports.findById(sportId).orElseThrow(() ->
                    new com.sporthub.exception.ResourceNotFoundException("SPORT_NOT_FOUND"));
            return plan(actor, sportId, sport.getName(), sport.getStatus(),
                    seasons.getObject().findBySportIdOrderByIdAsc(sportId).stream()
                            .map(RankSeasonEntity::snapshot).toList(), accounts(), now()).preview();
        });
    }

    public Result apply(long actor, long sportId, String fingerprint) {
        requireReady();
        var seasonRepo = seasons.getObject();
        var runner = new JpaSportTransactionRunner(em, manager, sports, seasonRepo, users, ranks);
        var store = new JpaRankCreationStore(em, manager, sports, users, ranks, seasonRepo, enrollments.getObject());
        return runner.execute(sportId, null, scope -> {
            participant.getObject().verifyLineage(em);
            var initial = accounts();
            var locked = new TreeSet<>(eligible(initial));
            locked.add(actor);
            locked.forEach(scope::lockUser);
            if (!new JpaSeasonAuthorization(em).hasCurrentGrant(null, actor, Grant.MANAGE_RANK_SEASONS))
                throw new SecurityException("Current persisted Season grant required");
            var current = accounts();
            if (!eligible(current).equals(eligible(initial))) throw new ConflictException("PLAN_CHANGED");
            var sport = scope.sport();
            var history = scope.seasons().stream().map(RankSeasonEntity::snapshot).toList();
            var occurred = now();
            var plan = plan(actor, sportId, sport.getName(), sport.getStatus(), history, current, occurred);
            var preview = plan.preview();
            if (!preview.fingerprint().equals(fingerprint)) throw new ConflictException("PLAN_CHANGED");
            if (preview.reason() != null && !"NO_MISSING_RANKS".equals(preview.reason()))
                throw new ConflictException(preview.reason());
            var context = store.context(scope);
            for (long user : plan.missing()) {
                if (context.findRankOfLockedUser(user).isPresent()) throw new ConflictException("PLAN_CHANGED");
                RankCreationCore.insertLocked(user, sportId, context, plan.active(), occurred);
            }
            if (!plan.missing().isEmpty() && !admitsAccountRank(sportId, history, now()))
                throw new ConflictException("SEASON_WINDOW_CHANGED");
            return new Result(preview.plannedRanks(), preview.plannedEnrollments(), preview.alreadyRanked(),
                    preview.ineligible(), 0, 0);
        });
    }

    private Plan plan(long actor, long sportId, String name, SportStatus status,
            List<Season> history, Map<Long, Account> accounts, Instant occurred) {
        var window = window(sportId, history, occurred);
        var candidates = eligible(accounts);
        var rankByUser = em.createQuery(
                "select r from UserSportRank r where r.sport.id=:sport", UserSportRank.class)
                .setParameter("sport", sportId).getResultList().stream()
                .map(JpaRankCreationStore::snapshot).collect(Collectors.toMap(Rank::userId, Function.identity()));
        Map<Long, Enrollment> byUser = window.active().map(active ->
                enrollments.getObject().findBySeasonIdOrderByUserIdAsc(active.id()).stream()
                        .map(UserSeasonEnrollmentEntity::snapshot)
                        .collect(Collectors.toMap(Enrollment::userId, Function.identity()))).orElseGet(Map::of);
        var missing = new ArrayList<Long>();
        var evidence = new ArrayList<Object>(List.of("SPORT_RANK_BACKFILL_V1", actor, sportId, status));
        evidence.addAll(history);
        evidence.add(Objects.toString(window.reason(), ""));
        int alreadyRanked = 0;
        int conflicts = 0;
        for (long user : candidates) {
            var rank = rankByUser.get(user);
            var enrollment = byUser.get(user);
            evidence.add(user);
            evidence.add(rank);
            evidence.add(enrollment);
            if (rank == null) missing.add(user);
            else alreadyRanked++;
            if (window.active().isPresent() && enrollmentConflict(window.active().get(), rank, enrollment))
                conflicts++;
        }
        evidence.add(accounts.size() - candidates.size());
        var reason = status != SportStatus.ACTIVE ? "SPORT_INACTIVE" : window.reason();
        if (reason == null && conflicts > 0) reason = "ENROLLMENT_CONFLICT";
        if (reason == null && missing.isEmpty()) reason = "NO_MISSING_RANKS";
        int planned = reason == null ? missing.size() : 0;
        var shown = window.displayed();
        var season = shown == null ? null : new SeasonView(Long.toString(shown.id()), shown.status().name(),
                shown.version(), shown.startAt(), shown.endAt(), shown.enrollmentActivatedAt());
        return new Plan(new Preview(Long.toString(sportId), name, status.name(), season,
                candidates.size(), alreadyRanked, missing.size(), accounts.size() - candidates.size(),
                conflicts, planned, window.active().isPresent() ? planned : 0, planned > 0, reason,
                SeasonFingerprint.hash(evidence)), window.active(), List.copyOf(missing));
    }

    static boolean enrollmentConflict(Season season, Rank rank, Enrollment enrollment) {
        if (rank == null) return enrollment != null;
        try {
            requireMatchingEnrollment(season, rank, enrollment);
            return false;
        } catch (ConflictException conflict) {
            return true;
        }
    }

    static Window window(long sportId, List<Season> history, Instant occurred) {
        var live = history.stream().filter(s -> s.status() == SeasonStatus.ACTIVE
                || s.status() == SeasonStatus.CLOSING).toList();
        var shown = live.size() == 1 ? live.getFirst() : null;
        try {
            if (admitsAccountRank(sportId, history, occurred))
                return new Window(shown, seasonBarrier(sportId, history), null);
        } catch (ConflictException invalid) {
            return new Window(shown, Optional.empty(), "SEASON_EVIDENCE_INVALID");
        }
        String reason = shown == null ? "ACTIVE_SEASON_REQUIRED"
                : shown.status() == SeasonStatus.CLOSING ? "SEASON_CLOSING"
                : !occurred.isBefore(shown.endAt()) ? "SEASON_ENDED" : "SEASON_NOT_STARTED";
        return new Window(shown, Optional.empty(), reason);
    }

    private Map<Long, Account> accounts() {
        var result = new TreeMap<Long, Account>();
        for (var row : em.createQuery("""
                select u.id,u.status,r.name from User u
                left join u.userRoles ur left join ur.role r order by u.id
                """, Object[].class).getResultList()) {
            var account = result.computeIfAbsent((Long) row[0],
                    id -> new Account((UserStatus) row[1], new ArrayList<>()));
            if (row[2] != null) account.roles().add((String) row[2]);
        }
        return result;
    }

    private static List<Long> eligible(Map<Long, Account> accounts) {
        return accounts.entrySet().stream().filter(entry -> AccountRankInitialization.eligibleForCatchUp(
                entry.getValue().status(), entry.getValue().roles())).map(Map.Entry::getKey).toList();
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private void requireReady() {
        if (workflow.getIfAvailable() == null || participant.getIfAvailable() == null)
            throw new IllegalStateException("WORKFLOW_RUNTIME_NOT_READY");
    }
}
