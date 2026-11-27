package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.entity.*;
import com.sporthub.service.*;
import com.sporthub.repository.*;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;

/** Real terminal writer/core/evidence adapter/runner, mocked DB boundaries. No Docker or DB proof.
 * Queries below model persisted inventories. No mock VERIFIED port or synthetic runtime receipt.
 */
class JpaSeasonTerminalWriterTest {
    final JpaSeasonLifecycleWriterTest base=new JpaSeasonLifecycleWriterTest();
    final List<UserSeasonRankResultEntity> snapshots=new ArrayList<>();
    final List<RankSeasonFinalizationAuditEntity> finals=new ArrayList<>();
    final List<RankSeasonVoidAuditEntity> voids=new ArrayList<>();
    List<Object[]> matchRows=List.of(), canonicalMatchRows=List.of(), canonicalParticipantRows=List.of(), totals=List.of(), chains=List.of();
    UserSportRank low, high;
    JpaSeasonLifecycleWriter writer;
    @BeforeEach void setup() {
        base.setup(); base.state(SeasonStatus.CLOSING,3,JpaSeasonLifecycleWriterTest.START); base.rank();
        low=base.ranks.findLockedByUserAndSport(7L,2L).orElseThrow();
        var user=new User(); user.setId(3L); high=new UserSportRank(); high.setId(33L); high.setUser(user); high.setSport(base.sport); high.setRatingPoints(-1);
        when(base.ids.getResultList()).thenReturn(List.of(3L,7L)); when(base.users.findLockedById(3L)).thenReturn(Optional.of(user));
        when(base.ranks.findLockedByUserAndSport(3L,2L)).thenReturn(Optional.of(high));
        when(base.em.find(UserSportRank.class,33L)).thenReturn(high); when(base.em.find(UserSportRank.class,77L)).thenReturn(low);
        var start=JpaSeasonLifecycleWriterTest.START;
        when(base.enrollments.findBySeasonIdOrderByUserIdAsc(5L)).thenReturn(List.of(
            UserSeasonEnrollmentEntity.from(new Enrollment(5,2,3,33,2,-1,"IRON",0,0,0,0,EnrollmentSource.FRESH_START,start,start)),
            UserSeasonEnrollmentEntity.from(new Enrollment(5,2,7,77,2,-101,"IRON",3,3,0,0,EnrollmentSource.LEGACY_CARRY_FORWARD,start,start))));
        when(base.audits.findBySeasonIdOrderByIdAsc(5L)).thenReturn(List.of(
            RankSeasonLifecycleAuditEntity.from(new RankSeasonLifecycleAuditEntity.Data(5,2,null,"UPCOMING",0,1,"MANUAL",9L,start)),
            RankSeasonLifecycleAuditEntity.from(new RankSeasonLifecycleAuditEntity.Data(5,2,"UPCOMING","ACTIVE",1,2,"MANUAL",9L,start)),
            RankSeasonLifecycleAuditEntity.from(new RankSeasonLifecycleAuditEntity.Data(5,2,"ACTIVE","CLOSING",2,3,"MANUAL",9L,JpaSeasonLifecycleWriterTest.END))));
        terminalRows(UserSeasonRankResultEntity.class,snapshots); terminalRows(RankSeasonFinalizationAuditEntity.class,finals); terminalRows(RankSeasonVoidAuditEntity.class,voids);
        when(base.em.createNativeQuery(anyString())).thenAnswer(call -> {
            String sql=call.getArgument(0); var query=mock(Query.class,RETURNS_SELF);
            when(query.getResultList()).thenAnswer(read -> sql.startsWith("SELECT m.id,t.sport_id") ? (sql.contains("DATE_FORMAT") ? canonicalMatchRows : matchRows)
                : sql.startsWith("SELECT p.id,p.match_id") ? canonicalParticipantRows
                : sql.startsWith("SELECT p.user_id,COUNT") ? totals : sql.startsWith("SELECT p.user_id,p.rating_before") ? chains : List.of());
            when(query.getSingleResult()).thenReturn(sql.contains("information_schema.columns")?4L:sql.contains("rank_season_lifecycle_audits")?2L:0L);
            return query;
        });
        doAnswer(call -> {
            Object row=call.getArgument(0); ReflectionTestUtils.setField(row,"id",100L+snapshots.size()+finals.size()+voids.size());
            if(row instanceof UserSeasonRankResultEntity r) snapshots.add(r);
            else if(row instanceof RankSeasonFinalizationAuditEntity r) finals.add(r);
            else if(row instanceof RankSeasonVoidAuditEntity r) voids.add(r);
            return null;
        }).when(base.em).persist(any());
        var runner=new JpaSportTransactionRunner(base.em,base.tx,base.sports,base.seasons,base.users,base.ranks);
        var coordinator=new JpaMatchSeasonCoordinator(runner,base.em,Clock.fixed(JpaSeasonLifecycleWriterTest.END,ZoneOffset.UTC));
        @SuppressWarnings("unchecked") var schedule=(org.springframework.beans.factory.ObjectProvider<MatchSchedulePolicy>)mock(org.springframework.beans.factory.ObjectProvider.class);
        var matchWriter=new MatchLifecycleService(mock(MatchRepository.class),base.users,mock(RankService.class),new EloService(),
            mock(MatchHistoryService.class),mock(TournamentRosterGateway.class),base.em,schedule);
        matchWriter.configureSeasonCoordinator(coordinator);
        writer=new JpaSeasonLifecycleWriter(base.store,base.em,base.grants,new JpaSeasonMatchEvidence(base.em,coordinator),
            Clock.fixed(JpaSeasonLifecycleWriterTest.END,ZoneOffset.UTC));
        // Mock transaction manager does not set thread metadata. Restore this test-only flag in @AfterEach.
        doAnswer(call->{org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(true);return base.status;})
            .when(base.tx).getTransaction(any());
        doAnswer(call->{org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(false);return null;})
            .when(base.tx).commit(any());
        doAnswer(call->{org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(false);return null;})
            .when(base.tx).rollback(any());
    }
    <T>void terminalRows(Class<T> type,List<T> rows) {
        @SuppressWarnings("unchecked") var q=(TypedQuery<T>)mock(TypedQuery.class,RETURNS_SELF);
        when(q.getResultList()).thenAnswer(call->List.copyOf(rows)); when(base.em.createQuery(anyString(),eq(type))).thenReturn(q);
    }
    @AfterEach void restoreThreadFlag() { org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(false); }
    String fingerprint(boolean finalize) {
        var evidence=writer.terminalEvidence(2,5,9,finalize);
        assertEquals(SeasonEvidencePort.Status.VERIFIED,evidence.scope().status()); assertTrue(evidence.fingerprint().matches("[0-9A-F]{64}"));
        return evidence.fingerprint();
    }
    @Test void finalizeSnapshotsBeforeSignedResetAndPreservesEveryLifetimeCounter() {
        String hash=fingerprint(true); clearInvocations(base.tx,base.em);
        var observed=new ArrayList<String>();
        doAnswer(call->{observed.add(low.getRatingPoints()+":"+high.getRatingPoints()+":"+snapshots.size());return null;}).when(base.em).flush();
        var result=writer.finalizeSeason(2,5,3,9,hash,"FINALIZE_SEASON_V1");
        assertTrue(result.changed()); assertEquals(SeasonStatus.CLOSED,result.status()); assertEquals(4,result.version());
        assertEquals(List.of(3L,7L),snapshots.stream().map(UserSeasonRankResultEntity::getUserId).toList());
        assertEquals(List.of(1,2),snapshots.stream().map(UserSeasonRankResultEntity::getFinalPosition).toList());
        assertEquals(List.of(-1,-101),snapshots.stream().map(UserSeasonRankResultEntity::getFinalRating).toList());
        assertEquals(List.of(-1,-51),snapshots.stream().map(UserSeasonRankResultEntity::getNextSeasonInitialRating).toList());
        assertEquals("-101:-1:2",observed.getFirst()); assertEquals(-51,low.getRatingPoints()); assertEquals(-1,high.getRatingPoints());
        assertEquals(3,low.getRankedMatches()); assertEquals(3,low.getWins()); assertEquals(0,low.getLosses()); assertEquals(0,low.getDraws());
        assertEquals(0,high.getRankedMatches()); assertEquals("IRON",low.getRankTier()); assertEquals(JpaSeasonLifecycleWriterTest.END,base.season.getClosedAt());
        assertEquals(1,finals.size()); assertEquals(hash,finals.getFirst().getEvidenceFingerprint());
        assertEquals(JpaSeasonTerminalWriter.snapshotHash(snapshots),finals.getFirst().getSnapshotFingerprint());
        var order=inOrder(base.em,base.tx); order.verify(base.em,times(2)).persist(any(UserSeasonRankResultEntity.class)); order.verify(base.em).flush();
        order.verify(base.em).persist(any(RankSeasonFinalizationAuditEntity.class)); order.verify(base.tx).commit(base.status);
    }
    @Test void finalizedRetryChecksOriginalReceiptAndSnapshotsAndNeverResetsAgain() {
        String hash=fingerprint(true); var original=writer.finalizeSeason(2,5,3,9,hash,"FINALIZE_SEASON_V1");
        clearInvocations(base.em,base.tx); var retry=writer.finalizeSeason(2,5,3,9,hash.toLowerCase(Locale.ROOT),"FINALIZE_SEASON_V1");
        assertFalse(retry.changed()); assertEquals(original.auditId(),retry.auditId()); assertEquals(-51,low.getRatingPoints());
        verify(base.em,never()).persist(any());
        assertThrows(ConflictException.class,()->writer.finalizeSeason(2,5,4,9,hash,"FINALIZE_SEASON_V1"));
        assertThrows(ConflictException.class,()->writer.finalizeSeason(2,5,3,9,"F".repeat(64),"FINALIZE_SEASON_V1"));
        ReflectionTestUtils.setField(snapshots.getFirst(),"finalRating",5);
        assertThrows(ConflictException.class,()->writer.finalizeSeason(2,5,3,9,hash,"FINALIZE_SEASON_V1"));
    }
    @Test void snapshotFailureRequestsRollbackBeforeAnyResetOrSuccess() {
        String hash=fingerprint(true); clearInvocations(base.tx);
        doThrow(new IllegalStateException("snapshot failure")).when(base.em).persist(any(UserSeasonRankResultEntity.class));
        assertThrows(IllegalStateException.class,()->writer.finalizeSeason(2,5,3,9,hash,"FINALIZE_SEASON_V1"));
        assertEquals(-101,low.getRatingPoints()); assertEquals(SeasonStatus.CLOSING,base.season.getStatus());
        verify(base.tx).rollback(base.status); verify(base.tx,never()).commit(any());
    }
    @Test void auditFailureAfterResetRequestsRollbackAndCannotReturnReceipt() {
        String hash=fingerprint(true); clearInvocations(base.tx);
        doAnswer(call->{assertEquals(-51,low.getRatingPoints());assertEquals(2,snapshots.size());throw new IllegalStateException("audit failure");})
            .when(base.em).persist(any(RankSeasonFinalizationAuditEntity.class));
        assertThrows(IllegalStateException.class,()->writer.finalizeSeason(2,5,3,9,hash,"FINALIZE_SEASON_V1"));
        verify(base.tx).rollback(base.status); verify(base.tx,never()).commit(any()); // Mockito does NOT prove DB rollback.
    }
    @Test void voidUsesRealEmptyInventoryAndKeepsRanksAndLifetimeWithIdempotentReceipt() {
        String hash=fingerprint(false); var result=writer.voidSeason(2,5,3,9,hash,"\u00a0 Empty season \u0085");
        assertEquals(SeasonStatus.VOIDED,result.status()); assertEquals(4,result.version()); assertEquals(-101,low.getRatingPoints());
        assertEquals(3,low.getWins()); assertEquals(3,low.getRankedMatches()); assertTrue(snapshots.isEmpty()); assertTrue(finals.isEmpty());
        assertEquals(1,voids.size()); assertEquals("A",voids.getFirst().getEmptyClassification()); assertEquals("Empty season",voids.getFirst().getReason());
        assertEquals(base.season.getVoidedAt(),voids.getFirst().getCreatedAt());
        clearInvocations(base.em); assertFalse(writer.voidSeason(2,5,3,9,hash,"Empty season").changed()); verify(base.em,never()).persist(any());
        assertThrows(ConflictException.class,()->writer.voidSeason(2,5,3,9,hash,"Different reason"));
    }
    @Test void voidRejectsRatedSequenceAndChangedBaselinesWithoutWrites() {
        String hash=fingerprint(false); ReflectionTestUtils.setField(base.season,"resultSequence",1L);
        assertThrows(ConflictException.class,()->writer.voidSeason(2,5,3,9,hash,"Empty")); verify(base.em,never()).persist(any());
        ReflectionTestUtils.setField(base.season,"resultSequence",0L); low.setRatingPoints(-100);
        assertThrows(ConflictException.class,()->writer.voidSeason(2,5,3,9,hash,"Empty")); verify(base.em,never()).persist(any());
    }
    @Test void mismatchedEvidenceAndRevokedGrantCannotWriteAndRetryNeedsCurrentGrant() {
        String hash=fingerprint(true);
        assertThrows(ConflictException.class,()->writer.finalizeSeason(2,5,3,9,"0".repeat(64),"FINALIZE_SEASON_V1")); verify(base.em,never()).persist(any());
        writer.finalizeSeason(2,5,3,9,hash,"FINALIZE_SEASON_V1");
        when(base.grants.hasCurrentGrant(any(),anyLong(),any())).thenReturn(false);
        assertThrows(SecurityException.class,()->writer.finalizeSeason(2,5,3,9,hash,"FINALIZE_SEASON_V1"));
    }
    void ratedResult() {
        ReflectionTestUtils.setField(base.season,"resultSequence",1L);
        high.setRatingPoints(15); high.setRankedMatches(1); high.setWins(1);
        low.setRatingPoints(-117); low.setRankedMatches(4); low.setLosses(1);
        matchRows=Collections.singletonList(new Object[]{1L,2L,5L,2,1L,JpaMatchSeasonCoordinator.POLICY,"COMPLETED",
            JpaSeasonLifecycleWriterTest.END,JpaSeasonLifecycleWriterTest.END,JpaSeasonLifecycleWriterTest.START,11,7,20L,2L,0L,1L,1L});
        // Canonical SQL returns UTC DATE_FORMAT strings + author/team IDs, NOT inventory counts.
        canonicalMatchRows=Collections.singletonList(new Object[]{1L,2L,5L,2,1L,JpaMatchSeasonCoordinator.POLICY,"COMPLETED",
            "2026-11-27 08:00:00.000000","2026-11-27 09:00:00.000000","2026-11-27 09:00:00.000000","2026-11-27 09:00:00.000000",
            9L,11,7,20L,20L,21L});
        canonicalParticipantRows=List.of(new Object[]{1001L,1L,3L,20L,"WIN",-1,16,15,"IRON","IRON"},
            new Object[]{1002L,1L,7L,21L,"LOSS",-101,-16,-117,"IRON","IRON"});
        totals=List.of(new Object[]{3L,1L,1L,0L,0L,16L},new Object[]{7L,1L,0L,1L,0L,-16L});
        chains=List.of(new Object[]{3L,-1,16,15,"IRON","IRON"},new Object[]{7L,-101,-16,-117,"IRON","IRON"});
    }
    @Test void ratedFinalizeReconcilesPersistedReceiptsAndSubtractsLifetimeBaselines() {
        ratedResult(); String hash=fingerprint(true); assertEquals(hash,fingerprint(true),"Identical persisted evidence has stable fingerprint");
        writer.finalizeSeason(2,5,3,9,hash,"FINALIZE_SEASON_V1");
        assertEquals(7,high.getRatingPoints()); assertEquals(-59,low.getRatingPoints());
        assertEquals(List.of(1,1),snapshots.stream().map(UserSeasonRankResultEntity::getRankedMatches).toList());
        assertEquals(List.of(1,0),snapshots.stream().map(UserSeasonRankResultEntity::getWins).toList());
        assertEquals(List.of(0,1),snapshots.stream().map(UserSeasonRankResultEntity::getLosses).toList());
        assertEquals(4,low.getRankedMatches()); assertEquals(3,low.getWins()); assertEquals(1,low.getLosses());
        assertFalse(writer.finalizeSeason(2,5,3,9,hash,"FINALIZE_SEASON_V1").changed());
    }
    @Test void corruptReceiptChainCannotBeUsedAsTerminalEvidence() {
        ratedResult(); chains=List.of(new Object[]{3L,0,15,15,"IRON","IRON"},new Object[]{7L,-101,-16,-117,"IRON","IRON"});
        var result=writer.terminalEvidence(2,5,9,true); assertEquals(SeasonEvidencePort.Status.BLOCKED,result.scope().status());
        assertNull(result.fingerprint());
        assertThrows(ConflictException.class,()->writer.finalizeSeason(2,5,3,9,"A".repeat(64),"FINALIZE_SEASON_V1"));
        verify(base.em,never()).persist(any());
    }
    @Test void voidWithoutAnyRanksUsesClassificationBAndNoSnapshots() {
        when(base.ids.getResultList()).thenReturn(List.of()); when(base.enrollments.findBySeasonIdOrderByUserIdAsc(5L)).thenReturn(List.of());
        var preview=writer.terminalEvidence(2,5,9,false); assertEquals(SeasonEvidencePort.EmptyClassification.B,preview.classification());
        assertTrue(writer.voidSeason(2,5,3,9,preview.fingerprint(),"No enrollments").changed());
        assertEquals("B",voids.getFirst().getEmptyClassification()); assertTrue(snapshots.isEmpty());
        assertFalse(writer.voidSeason(2,5,3,9,preview.fingerprint(),"No enrollments").changed());
    }
    @Test void terminalRetriesDoNotOverwriteLaterSeasonRatings() {
        String hash=fingerprint(false); writer.voidSeason(2,5,3,9,hash,"Empty");
        low.setRatingPoints(200); low.setRankTier("SILVER");
        assertFalse(writer.voidSeason(2,5,3,9,hash,"Empty").changed()); assertEquals(200,low.getRatingPoints());
    }
    enum InvalidCompletion { MISSING_END, MISSING_AUTHOR, MISSING_START, MISSING_RECORDED, MISSING_PROCESSED,
        END_BEFORE_START, RECORDED_DIFFERS_FROM_END, PROCESSED_DIFFERS_FROM_RECORDED, MALFORMED_END, NON_MICROSECOND_END, INVALID_AUTHOR }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(InvalidCompletion.class)
    void incompleteCanonicalCompletionBlocksFingerprintAndFinalizeWithoutMutation(InvalidCompletion invalid) {
        ratedResult(); var canonical=canonicalMatchRows.getFirst();
        switch(invalid) {
            case MISSING_END -> canonical[8]=null;
            case MISSING_AUTHOR -> canonical[11]=null;
            case MISSING_START -> canonical[7]=null;
            case MISSING_RECORDED -> canonical[9]=null;
            case MISSING_PROCESSED -> canonical[10]=null;
            case END_BEFORE_START -> { canonical[8]="2026-11-27 07:59:59.999999"; canonical[9]=canonical[8]; canonical[10]=canonical[8]; }
            case RECORDED_DIFFERS_FROM_END -> canonical[9]="2026-11-27 09:00:01.000000";
            case PROCESSED_DIFFERS_FROM_RECORDED -> canonical[10]="2026-11-27 09:00:01.000000";
            case MALFORMED_END -> canonical[8]="not-a-date";
            case NON_MICROSECOND_END -> canonical[8]="2026-11-27 09:00:00.000000001";
            case INVALID_AUTHOR -> canonical[11]=0L;
        }
        // All pre-existing inventory/participant/score/Elo gates remain valid; corruption is canonical-only.
        assertEquals(17,matchRows.getFirst().length); assertEquals(17,canonical.length); assertNotSame(matchRows.getFirst(),canonical);
        var result=writer.terminalEvidence(2,5,9,true);
        assertEquals(SeasonEvidencePort.Status.BLOCKED,result.scope().status()); assertNull(result.fingerprint());
        assertThrows(ConflictException.class,()->writer.finalizeSeason(2,5,3,9,"A".repeat(64),"FINALIZE_SEASON_V1"));
        assertTrue(snapshots.isEmpty()); assertTrue(finals.isEmpty()); assertTrue(voids.isEmpty());
        assertEquals(15,high.getRatingPoints()); assertEquals(-117,low.getRatingPoints());
        assertEquals(1,high.getRankedMatches()); assertEquals(4,low.getRankedMatches());
        assertEquals(SeasonStatus.CLOSING,base.season.getStatus()); assertEquals(3,base.season.getVersion());
        assertNull(base.season.getClosedAt()); assertNull(base.season.getVoidedAt());
        verify(base.em,never()).persist(any());
    }
    @Test void completionAfterSeasonEndIsValidAndFingerprintKeepsItsExistingEncoding() {
        ratedResult(); var canonical=canonicalMatchRows.getFirst();
        canonical[8]="2026-11-27 09:00:30.123456"; canonical[9]=canonical[8]; canonical[10]=canonical[8];
        var late=JpaSeasonLifecycleWriterTest.END.plusSeconds(30).plusNanos(123456000);
        matchRows.getFirst()[7]=late; matchRows.getFirst()[8]=late;
        var port=(SeasonEvidencePort)ReflectionTestUtils.getField(writer,"evidence");
        writer=new JpaSeasonLifecycleWriter(base.store,base.em,base.grants,port,Clock.fixed(late.plusSeconds(1),ZoneOffset.UTC));
        String hash=fingerprint(true); assertEquals(hash,fingerprint(true));
        var fields=new ArrayList<Object>(List.of("JAVA_SEASON_EVIDENCE_V1","FINALIZE",base.season.snapshot(),1L,"null"));
        base.enrollments.findBySeasonIdOrderByUserIdAsc(5L).forEach(e->fields.add(e.snapshot()));
        canonicalMatchRows.forEach(row->fields.addAll(Arrays.asList(row)));
        canonicalParticipantRows.forEach(row->fields.addAll(Arrays.asList(row)));
        assertEquals(SeasonFingerprint.hash(fields),hash,"Fingerprint field order/serialization is unchanged");
        assertTrue(writer.finalizeSeason(2,5,3,9,hash,"FINALIZE_SEASON_V1").changed());
        assertEquals(SeasonStatus.CLOSED,base.season.getStatus()); assertEquals(7,high.getRatingPoints()); assertEquals(-59,low.getRatingPoints());
    }
}
