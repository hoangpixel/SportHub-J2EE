package com.sporthub.batch;

import com.sporthub.batch.catalog.*;
import com.sporthub.batch.shared.*;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.security.*;
import com.sporthub.service.*;
import java.time.LocalTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CatalogBatchTransactionTest {
    @SuppressWarnings("unchecked")
    private static <T> T proxy(T service, JpaTransactionManager manager) {
        var p = new ProxyFactory(service);
        p.addAdvice(
                new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        return (T) p.getProxy();
    }

    @Test
    void courtSchedulesPricesAndVenueJoinChunkAndRollbackWhenReportFails() {
        var ds =
                new DriverManagerDataSource(
                        "jdbc:h2:mem:catalogbatch"
                                + UUID.randomUUID()
                                + ";MODE=MySQL;DB_CLOSE_DELAY=-1",
                        "sa",
                        "");
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(ds);
        factory.setPackagesToScan("com.sporthub.entity");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
        factory.afterPropertiesSet();
        try (var validation = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var em = SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
            var manager = new JpaTransactionManager(factory.getObject());
            manager.setDataSource(ds);
            var tx = new TransactionTemplate(manager);
            tx.setIsolationLevel(
                    org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
            var repos = new JpaRepositoryFactory(em);
            var users = repos.getRepository(UserRepository.class);
            var venues = repos.getRepository(VenueRepository.class);
            var sports = repos.getRepository(SportRepository.class);
            var courts = repos.getRepository(CourtRepository.class);
            var schedules = repos.getRepository(CourtScheduleRepository.class);
            var prices = repos.getRepository(CourtPriceRepository.class);
            var slots = repos.getRepository(TimeSlotRepository.class);
            long[] ids =
                    tx.execute(
                            status -> {
                                var user = new User();
                                user.setUsername("owner");
                                user.setEmail("owner@test.local");
                                em.persist(user);
                                var role = new Role();
                                role.setName("OWNER");
                                em.persist(role);
                                var ur = new UserRole();
                                ur.setId(new UserRoleId(user.getId(), role.getId()));
                                ur.setUser(user);
                                ur.setRole(role);
                                em.persist(ur);
                                var venue = new Venue();
                                venue.setOwner(user);
                                venue.setName("Existing venue");
                                venue.setAddress("Test street");
                                venue.setOpenTime(LocalTime.of(6, 0));
                                venue.setCloseTime(LocalTime.of(22, 0));
                                em.persist(venue);
                                var sport = new Sport();
                                sport.setName("Badminton");
                                sport.setDefaultMatchDurationMinutes(30);
                                em.persist(sport);
                                var slot = new TimeSlot();
                                slot.setStartTime(LocalTime.of(18, 0));
                                slot.setEndTime(LocalTime.of(18, 30));
                                slot.setStatus("ACTIVE");
                                em.persist(slot);
                                return new long[] {user.getId(), venue.getId(), sport.getId()};
                            });
            var access = mock(BatchAccess.class);
            when(access.require(eq("owner"), anyString())).thenReturn(ids[0]);
            var details = mock(CustomUserDetailsService.class);
            when(details.loadUserByUsername("owner"))
                    .thenReturn(
                            new CustomUserDetails(
                                    ids[0],
                                    "owner",
                                    "owner@test.local",
                                    "",
                                    true,
                                    List.of(new SimpleGrantedAuthority("ROLE_OWNER"))));
            var contracts = mock(ContractScope.class);
            when(contracts.venueAllowed(any(), eq(ids[1]))).thenReturn(true);
            var scope = new CatalogBatchScope(access, details, contracts);
            var actor = new BatchResource.Actor(ids[0], "owner");
            var courtService =
                    proxy(
                            new CourtService(courts, venues, sports, schedules, prices, slots),
                            manager);
            var courtResource =
                    new CourtBatchResource(
                            scope, courtService, courts, venues, sports, validation.getValidator());
            var row =
                    List.of(
                            "" + ids[1],
                            "" + ids[2],
                            "New court",
                            "PVC",
                            "4",
                            "100000",
                            "150000",
                            "17:00",
                            "21:00",
                            "");
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            tx.executeWithoutResult(
                                    status -> {
                                        courtResource.writeForActor(actor, row);
                                        em.flush();
                                        throw new IllegalStateException("ROW_REPORT_FAILED");
                                    }));
            assertEquals(0L, tx.execute(status -> courts.count()).longValue());
            assertEquals(0L, tx.execute(status -> schedules.count()).longValue());
            assertEquals(0L, tx.execute(status -> prices.count()).longValue());
            tx.executeWithoutResult(status -> courtResource.writeForActor(actor, row));
            assertEquals(1L, tx.execute(status -> courts.count()).longValue());
            assertEquals(7L, tx.execute(status -> schedules.count()).longValue());
            assertEquals(1L, tx.execute(status -> prices.count()).longValue());
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            tx.executeWithoutResult(
                                    status -> courtResource.writeForActor(actor, row)));
            var venueService =
                    proxy(
                            new VenueService(
                                    venues,
                                    users,
                                    contracts,
                                    mock(com.sporthub.repository.ReviewRepository.class)),
                            manager);
            var venueResource =
                    new VenueBatchResource(
                            scope, venueService, venues, users, validation.getValidator());
            var venueRow =
                    List.of(
                            "" + ids[0],
                            "New venue",
                            "New street",
                            "",
                            "",
                            "",
                            "0901234567",
                            "06:00",
                            "22:00",
                            "");
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            tx.executeWithoutResult(
                                    status -> {
                                        venueResource.writeForActor(actor, venueRow);
                                        em.flush();
                                        throw new IllegalStateException("ROW_REPORT_FAILED");
                                    }));
            assertEquals(1L, tx.execute(status -> venues.count()).longValue());
            tx.executeWithoutResult(status -> venueResource.writeForActor(actor, venueRow));
            assertEquals(2L, tx.execute(status -> venues.count()).longValue());
        } finally {
            factory.destroy();
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }
}
