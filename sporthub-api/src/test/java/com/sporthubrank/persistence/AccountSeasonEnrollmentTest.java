package com.sporthubrank.persistence;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.config.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import jakarta.persistence.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
class AccountSeasonEnrollmentTest {
    EntityManager em;TypedQuery<UserSeasonEnrollmentEntity> query;AccountSeasonEnrollment participant;
    final Instant start=Instant.parse("2026-01-01T00:00:00Z"),now=Instant.parse("2026-11-29T00:00:00Z"),end=Instant.parse("2027-01-01T00:00:00Z");
    Season season(){return new Season(1,2,SeasonStatus.ACTIVE,2,start,end,start);}
    @BeforeEach @SuppressWarnings("unchecked")void setup()throws Exception {em=mock(EntityManager.class);when(em.isJoinedToTransaction()).thenReturn(true);when(em.isOpen()).thenReturn(true);when(em.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));TransactionSynchronizationManager.setActualTransactionActive(true);TransactionSynchronizationManager.initSynchronization();TransactionSynchronizationManager.bindResource(em.getEntityManagerFactory(),new org.springframework.orm.jpa.EntityManagerHolder(em));query=mock(TypedQuery.class,RETURNS_SELF);when(em.createQuery(startsWith("select e"),eq(UserSeasonEnrollmentEntity.class))).thenReturn(query);when(query.getResultList()).thenReturn(List.of());var sources=new TreeMap<String,byte[]>();SeasonCompatibilityCandidate.baseline().forEach((k,v)->sources.put(k,v.getBytes(StandardCharsets.UTF_8)));for(String name:List.of(SeasonRegistrationCandidate.V8,SeasonRegistrationCandidate.V9))sources.put(name,Files.readAllBytes(Path.of("../docs/database/drafts/season-registration-v2/"+name.replace(".sql",".READY-FOR-REVIEW.sql"))));participant=new AccountSeasonEnrollment(em,sources,Clock.fixed(now,ZoneOffset.UTC));}
    @AfterEach void cleanup(){TransactionSynchronizationManager.unbindResourceIfPossible(em.getEntityManagerFactory());TransactionSynchronizationManager.clearSynchronization();TransactionSynchronizationManager.setActualTransactionActive(false);}
    @Test void newRankGetsNewRankEnrollmentInSameUnit(){participant.complete(new Rank(11,7,2,0,"IRON",0,0,0,0),true,Optional.of(season()));var value=org.mockito.ArgumentCaptor.forClass(UserSeasonEnrollmentEntity.class);verify(em).persist(value.capture());assertEquals(EnrollmentSource.NEW_RANK,value.getValue().getEnrollmentSource());assertEquals(11,value.getValue().getUserSportRankId());assertEquals(0,value.getValue().getInitialRating());assertEquals(now,value.getValue().getEnrolledAt());verify(em).flush();verify(em,never()).clear();}
    @Test void existingNegativeRankAndBaselinePreserved(){var rank=new Rank(11,7,2,-351,"IRON",10,2,7,1);var baseline=new Enrollment(1,2,7,11,2,-351,"IRON",10,2,7,1,EnrollmentSource.LEGACY_CARRY_FORWARD,start,start);var row=UserSeasonEnrollmentEntity.from(baseline);when(query.getResultList()).thenReturn(List.of(row));participant.complete(rank,false,Optional.of(season()));assertEquals(baseline,row.snapshot());verify(em,never()).persist(any());verify(em,never()).merge(any());}
    @Test void missingExistingEnrollmentCannotBeRepaired(){assertThrows(com.sporthub.exception.ConflictException.class,()->participant.complete(new Rank(11,7,2,0,"IRON",0,0,0,0),false,Optional.of(season())));verify(em,never()).persist(any());}
    @Test void authoritativeNoSeasonDoesNotInventEnrollment(){participant.complete(new Rank(11,7,2,0,"IRON",0,0,0,0),true,Optional.empty());verify(em,never()).createQuery(anyString(),eq(UserSeasonEnrollmentEntity.class));verify(em,never()).persist(any());}
    @Test void failedFlushPropagatesWithoutReceipt(){doThrow(new IllegalStateException("failure")).when(em).flush();assertThrows(IllegalStateException.class,()->participant.complete(new Rank(11,7,2,0,"IRON",0,0,0,0),true,Optional.of(season())));verify(em,never()).clear();}
}
