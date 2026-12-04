package com.sporthub.batch;

import com.sporthub.batch.shared.*;
import com.sporthub.batch.sports.SportBatchResource;
import com.sporthub.dto.request.SportRequest;
import com.sporthub.dto.response.SportResponse;
import com.sporthub.entity.Sport;
import com.sporthub.enums.SportStatus;
import com.sporthub.repository.SportRepository;
import com.sporthub.service.*;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.domain.*;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class SportBatchResourceTest {
    static final jakarta.validation.ValidatorFactory validation =
            Validation.buildDefaultValidatorFactory();
    SportRepository sports = mock(SportRepository.class);
    SportService service = mock(SportService.class);
    SportBatchResource resource =
            new SportBatchResource(service, sports, validation.getValidator());
    BatchResource.Actor actor = new BatchResource.Actor(7, "operator");
    List<String> valid = List.of(" Pickleball ", "Description", "15");

    @AfterAll
    static void closeValidation() {
        validation.close();
    }

    @Test
    void registersSportWithSeparateGlobalPermissionsAndNoSecretsOrCatchUp() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(SportService.class, () -> service);
            context.registerBean(SportRepository.class, () -> sports);
            context.registerBean(Validator.class, validation::getValidator);
            context.register(SportBatchResource.class, BatchRegistry.class);
            context.refresh();
            var registered = context.getBean(BatchRegistry.class).require("SPORT");
            assertInstanceOf(SportBatchResource.class, registered);
            assertEquals("CREATE_SPORT", registered.importPermission());
            assertEquals("VIEW_SPORTS", registered.exportPermission());
            assertEquals(
                    List.of("name", "description", "defaultMatchDurationMinutes"),
                    registered.importColumns());
            assertTrue(registered.secretColumns().isEmpty());
            assertTrue(registered.catchUpAction().isEmpty());
        }
    }

    @Test
    void validatesTrimsAndDelegatesOnlyToExistingCreateService() {
        assertTrue(resource.validateForActor(actor, valid).isEmpty());
        resource.writeForActor(actor, valid);
        var request = org.mockito.ArgumentCaptor.forClass(SportRequest.class);
        verify(service).createSport(request.capture());
        assertEquals("Pickleball", request.getValue().getName());
        assertEquals("Description", request.getValue().getDescription());
        assertEquals(15, request.getValue().getDefaultMatchDurationMinutes());
        assertNull(request.getValue().getIconUrl());
        verifyNoMoreInteractions(service);
    }

    @Test
    void rejectsBadNamesDescriptionsAndIntegerBounds() {
        for (String name : List.of("", "   ", "x".repeat(101)))
            assertTrue(resource.validate(List.of(name, "", "1")).contains("INVALID_NAME"));
        assertTrue(
                resource.validate(List.of("Sport", "x".repeat(501), "1"))
                        .contains("INVALID_DESCRIPTION"));
        for (String duration : List.of("", "0", "-1", "1.5", "1e2", "2147483648", "9".repeat(100)))
            assertTrue(
                    resource.validate(List.of("Sport", "", duration))
                            .contains("INVALID_DEFAULTMATCHDURATIONMINUTES"),
                    duration);
        assertTrue(resource.validate(List.of("Sport", "", "2147483647")).isEmpty());
        assertEquals(List.of("COLUMN_COUNT"), resource.validate(List.of("Sport")));
        verifyNoInteractions(service);
    }

    @Test
    void duplicateNamesAreCaseInsensitiveAndRevalidatedAtWrite() {
        assertEquals(
                resource.duplicateKeys(valid),
                resource.duplicateKeys(List.of("pickleball", "", "1")));
        assertTrue(resource.validate(valid).isEmpty());
        when(sports.existsByNameIgnoreCase("Pickleball")).thenReturn(true);
        assertEquals(List.of("SPORT_NAME_EXISTS"), resource.validateForActor(actor, valid));
        assertThrows(IllegalArgumentException.class, () -> resource.writeForActor(actor, valid));
        verifyNoInteractions(service);
    }

    @Test
    void exportUsesActualGettersNullFieldsAndEveryRequestedPage() {
        var response =
                new SportResponse(1L, "Pickleball", null, null, 15, SportStatus.ACTIVE, null, null);
        when(service.getAllSports("pickle", 0, 1))
                .thenReturn(new PageImpl<>(List.of(response), PageRequest.of(0, 1), 2));
        when(service.getAllSports("pickle", 1, 1))
                .thenReturn(new PageImpl<>(List.of(response), PageRequest.of(1, 1), 2));
        when(service.getAllSports("pickle", 2, 1)).thenReturn(Page.empty());
        for (int page = 0; page < 3; page++) {
            var rows = resource.exportForActor(actor, Map.of("keyword", "pickle"), page, 1);
            if (page < 2) {
                assertEquals(resource.exportColumns(), rows.getFirst().keySet());
                assertEquals("Pickleball", rows.getFirst().get("name"));
                assertEquals(15, rows.getFirst().get("defaultMatchDurationMinutes"));
                assertEquals(SportStatus.ACTIVE, rows.getFirst().get("status"));
                assertNull(rows.getFirst().get("iconUrl"));
            } else assertTrue(rows.isEmpty());
            verify(service).getAllSports("pickle", page, 1);
        }
        assertFalse(resource.exportColumns().contains("id"));
        assertThrows(
                IllegalArgumentException.class,
                () -> resource.validateFilters(Map.of("status", "ACTIVE")));
        assertThrows(
                IllegalArgumentException.class,
                () -> resource.validateFilters(Map.of("page", "1")));
        assertThrows(
                IllegalArgumentException.class,
                () -> resource.validateFilters(Map.of("sortBy", "id")));
    }

    @Test
    void realSportServiceJoinsOwningTransactionAndRollsBackOnLaterFailure() {

        var ds =
                new DriverManagerDataSource(
                        "jdbc:h2:mem:sportbatch"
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
        try {
            var em = SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
            var manager = new JpaTransactionManager(factory.getObject());
            manager.setDataSource(ds);
            var tx = new TransactionTemplate(manager);
            tx.setIsolationLevel(
                    org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
            var repository = new JpaRepositoryFactory(em).getRepository(SportRepository.class);
            var azure = mock(AzureBlobStorageService.class);
            var proxy = new ProxyFactory(new SportService(repository, azure));
            proxy.addAdvice(
                    new TransactionInterceptor(
                            manager, new AnnotationTransactionAttributeSource()));
            var adapter =
                    new SportBatchResource(
                            (SportService) proxy.getProxy(), repository, validation.getValidator());
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            tx.executeWithoutResult(
                                    status -> {
                                        adapter.writeForActor(actor, valid);
                                        em.flush();
                                        throw new IllegalStateException("ROW_REPORT_FAILED");
                                    }));
            assertEquals(0L, tx.execute(status -> repository.count()).longValue());
            tx.executeWithoutResult(status -> adapter.writeForActor(actor, valid));
            var saved =
                    tx.execute(
                            status -> repository.findByNameIgnoreCase("Pickleball").orElseThrow());
            assertEquals(SportStatus.ACTIVE, saved.getStatus());
            assertNull(saved.getIconUrl());
            assertThrows(
                    IllegalArgumentException.class,
                    () -> tx.executeWithoutResult(status -> adapter.writeForActor(actor, valid)));
            assertEquals(1L, tx.execute(status -> repository.count()).longValue());
            verifyNoInteractions(azure);
        } finally {
            factory.destroy();
        }
    }
}
