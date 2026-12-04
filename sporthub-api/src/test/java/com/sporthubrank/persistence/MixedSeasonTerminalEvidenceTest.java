package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;

class MixedSeasonTerminalEvidenceTest {
    JpaSeasonTerminalWriterTest f;

    @BeforeEach
    void setup() {
        f = new JpaSeasonTerminalWriterTest();
        f.setup();
        f.ratedResult();
    }

    @AfterEach
    void cleanup() {
        f.restoreThreadFlag();
    }

    SeasonLifecyclePolicy.State state() {
        return new SeasonLifecyclePolicy.State(f.base.season.snapshot(), 1, "Season", 1);
    }

    SeasonLifecycleStore.Context context() {
        return new SeasonLifecycleStore.Context(
                2,
                true,
                true,
                List.of(state()),
                List.of(
                        new Rank(33, 3, 2, 11, "IRON", 1, 1, 0, 0),
                        new Rank(77, 7, 2, -113, "IRON", 4, 3, 1, 0)),
                f.base.enrollments.findBySeasonIdOrderByUserIdAsc(5).stream()
                        .map(UserSeasonEnrollmentEntity::snapshot)
                        .toList(),
                Set.of(SeasonStatus.UPCOMING, SeasonStatus.ACTIVE, SeasonStatus.CLOSING));
    }

    Object[] unrankedInventory() {
        return new Object[] {
            2L,
            2L,
            5L,
            2,
            null,
            JpaMatchSeasonCoordinator.UNRANKED_POLICY,
            "COMPLETED",
            JpaSeasonLifecycleWriterTest.END,
            null,
            JpaSeasonLifecycleWriterTest.START,
            21,
            15,
            20L,
            0L,
            0L,
            0L,
            0L
        };
    }

    Object[] unrankedCanonical() {
        var row = f.canonicalMatchRows.getFirst().clone();
        row[0] = 2L;
        row[4] = null;
        row[5] = JpaMatchSeasonCoordinator.UNRANKED_POLICY;
        row[10] = null;
        return row;
    }

    @Test
    void mixedInventoryCountsOnlyRankedSequencesAndForbidsUnrankedRatingFacts() {
        var u = unrankedInventory();
        assertEquals(
                SeasonEvidencePort.Status.VERIFIED,
                JpaSeasonMatchEvidence.inventory(
                        context(), state(), List.of(f.matchRows.getFirst(), u)));
        for (int column : List.of(4, 8, 13, 14, 15, 16)) {
            var bad = u.clone();
            bad[column] = 1L;
            assertNotEquals(
                    SeasonEvidencePort.Status.VERIFIED,
                    JpaSeasonMatchEvidence.inventory(
                            context(), state(), List.of(f.matchRows.getFirst(), bad)),
                    "column " + column);
        }
        var wrong = u.clone();
        wrong[2] = 99L;
        assertEquals(
                SeasonEvidencePort.Status.BLOCKED,
                JpaSeasonMatchEvidence.inventory(
                        context(), state(), List.of(f.matchRows.getFirst(), wrong)));
    }

    @Test
    void ratedReplayKeepsOriginalDeltasAndCountersInMixedSeason() {
        var mixed = List.of(f.canonicalMatchRows.getFirst(), unrankedCanonical());
        assertTrue(
                JpaSeasonMatchEvidence.replaysRatedPolicy(
                        context(), state(), mixed, f.canonicalParticipantRows, Map.of()));
        var injected = f.canonicalParticipantRows.getFirst().clone();
        injected[0] = 999L;
        injected[1] = 2L;
        injected[5] = 0;
        injected[6] = 0;
        injected[7] = 0;
        var forged = new ArrayList<>(f.canonicalParticipantRows);
        forged.add(injected);
        assertFalse(
                JpaSeasonMatchEvidence.replaysRatedPolicy(
                        context(), state(), mixed, forged, Map.of()));
        var changed = f.canonicalParticipantRows.getFirst().clone();
        changed[6] = 0;
        assertFalse(
                JpaSeasonMatchEvidence.replaysRatedPolicy(
                        context(),
                        state(),
                        mixed,
                        List.of(changed, f.canonicalParticipantRows.get(1)),
                        Map.of()));
    }

    @Test
    void canonicalMixedMetadataRejectsNullOrFakeRatedProvenance() {
        var u = unrankedCanonical();
        assertEquals(
                Boolean.TRUE,
                ReflectionTestUtils.invokeMethod(
                        JpaSeasonMatchEvidence.class,
                        "completeMetadata",
                        state(),
                        List.of(f.canonicalMatchRows.getFirst(), u)));
        for (int column : List.of(4, 10, 7, 8, 9)) {
            var bad = u.clone();
            bad[column] = column == 4 ? 1L : column == 10 ? "2026-11-27 09:00:00.000000" : null;
            assertEquals(
                    Boolean.FALSE,
                    ReflectionTestUtils.invokeMethod(
                            JpaSeasonMatchEvidence.class,
                            "completeMetadata",
                            state(),
                            List.of(f.canonicalMatchRows.getFirst(), bad)));
        }
    }

    @Test
    void structuralUnrankedRowsCannotBypassMissingActualCoordinator() {
        f.matchRows = List.of(f.matchRows.getFirst(), unrankedInventory());
        f.canonicalMatchRows = List.of(f.canonicalMatchRows.getFirst(), unrankedCanonical());
        f.assertFinalizationRejectedWithoutMutation();
    }
}
