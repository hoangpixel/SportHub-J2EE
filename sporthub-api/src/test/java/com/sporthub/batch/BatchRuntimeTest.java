package com.sporthub.batch;

import com.sporthub.batch.shared.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.batch.core.repository.support.JobRepositoryFactoryBean;
import org.springframework.batch.core.explore.support.JobExplorerFactoryBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.task.SyncTaskExecutor;

class BatchRuntimeTest {
    DriverManagerDataSource ds;
    JdbcTemplate jdbc;
    DataSourceTransactionManager tx;
    BatchAccess access;
    BatchResource resource;
    BatchLineageGate gate;
    BatchReports reports;
    BatchService service;
    org.springframework.batch.core.repository.JobRepository repository;
    org.springframework.batch.core.explore.JobExplorer explorer;

    @BeforeEach
    void setup() throws Exception {
        ds =
                new DriverManagerDataSource(
                        "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(ds);
        tx = new DataSourceTransactionManager(ds);
        new ResourceDatabasePopulator(
                        new ClassPathResource("org/springframework/batch/core/schema-h2.sql"))
                .execute(ds);
        jdbc.execute(
                "CREATE TABLE sporthub_batch_artifacts(execution_id BIGINT PRIMARY KEY,actor_user_id BIGINT,resource_id VARCHAR(30),payload BLOB,expires_at TIMESTAMP)");
        jdbc.execute(
                "CREATE TABLE sporthub_batch_row_reports(execution_id BIGINT,csv_row_number INT,outcome VARCHAR(20),code VARCHAR(80),PRIMARY KEY(execution_id,csv_row_number))");
        jdbc.execute("CREATE TABLE fixture_accounts(name VARCHAR(50) PRIMARY KEY)");
        jdbc.execute("CREATE TABLE fixture_profiles(name VARCHAR(50))");
        jdbc.execute("CREATE TABLE fixture_roles(name VARCHAR(50))");
        jdbc.execute("CREATE TABLE fixture_ranks(name VARCHAR(50))");
        var factory = new JobRepositoryFactoryBean();
        factory.setDataSource(ds);
        factory.setTransactionManager(tx);
        factory.setDatabaseType("H2");
        factory.afterPropertiesSet();
        repository = factory.getObject();
        var exploration = new JobExplorerFactoryBean();
        exploration.setDataSource(ds);
        exploration.setTransactionManager(tx);
        exploration.afterPropertiesSet();
        explorer = exploration.getObject();
        access = mock(BatchAccess.class);
        when(access.require(eq("admin"), anyString())).thenReturn(7L);
        when(access.allows(anyString(), anyString())).thenReturn(true);
        gate = mock(BatchLineageGate.class);
        reports = new BatchReports(ds);
        resource = mock(BatchResource.class);
        when(resource.id()).thenReturn("ACCOUNT");
        when(resource.importPermission()).thenReturn("CREATE_USER");
        when(resource.exportPermission()).thenReturn("VIEW_USERS");
        when(resource.importColumns())
                .thenReturn(List.of("username", "email", "fullName", "password"));
        when(resource.secretColumns()).thenReturn(Set.of("password"));
        when(resource.validate(anyList())).thenReturn(List.of());
        when(resource.exportColumns()).thenReturn(Set.of("username"));
        doAnswer(
                        call -> {
                            var row = (List<String>) call.getArgument(0);
                            for (String table :
                                    List.of(
                                            "fixture_accounts",
                                            "fixture_profiles",
                                            "fixture_roles",
                                            "fixture_ranks"))
                                jdbc.update(
                                        "INSERT INTO " + table + "(name) VALUES(?)",
                                        row.getFirst());
                            return null;
                        })
                .when(resource)
                .write(anyList());
        when(resource.validateForActor(any(), anyList()))
                .thenAnswer(call -> resource.validate(call.getArgument(1)));
        doAnswer(
                        call -> {
                            resource.write(call.getArgument(1));
                            return null;
                        })
                .when(resource)
                .writeForActor(any(), anyList());
        when(resource.exportForActor(any(), anyMap(), anyInt(), anyInt()))
                .thenAnswer(
                        call ->
                                resource.exportPage(
                                        call.getArgument(1),
                                        call.getArgument(2),
                                        call.getArgument(3)));
        service =
                new BatchService(
                        new BatchRegistry(List.of(resource)),
                        access,
                        repository,
                        explorer,
                        tx,
                        new SyncTaskExecutor(),
                        ds,
                        gate,
                        reports);
    }

    BatchService.Preview preview(String name) {
        return service.preview(
                "admin",
                "ACCOUNT",
                ("username,email,fullName,password\n"
                                + name
                                + ",a@example.test,A,PrivateInput123!\n")
                        .getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void sportPreviewUsesItsDuplicateKeysAndWorkerRechecksPersistedCreatePermission() {
        try (var validation = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var sports = mock(com.sporthub.repository.SportRepository.class);
            var sportService = mock(com.sporthub.service.SportService.class);
            var adapter =
                    new com.sporthub.batch.sports.SportBatchResource(
                            sportService, sports, validation.getValidator());
            var queued = new java.util.concurrent.atomic.AtomicReference<Runnable>();
            var actual =
                    new BatchService(
                            new BatchRegistry(List.of(adapter)),
                            access,
                            repository,
                            explorer,
                            tx,
                            queued::set,
                            ds,
                            gate,
                            reports);
            var preview =
                    actual.preview(
                            "admin",
                            "SPORT",
                            "name,description,defaultMatchDurationMinutes\nPickleball,,15\n pickleball ,,10\n"
                                    .getBytes(StandardCharsets.UTF_8));
            assertEquals(1, preview.valid());
            assertEquals(1, preview.invalid());
            assertTrue(preview.errors().getFirst().codes().contains("DUPLICATE_IN_FILE"));
            var id =
                    actual.importRows(
                            "admin",
                            "SPORT",
                            preview.token(),
                            preview.digest(),
                            UUID.randomUUID().toString());
            when(access.require("admin", "CREATE_SPORT"))
                    .thenThrow(new SecurityException("REVOKED"));
            queued.get().run();
            assertEquals(
                    org.springframework.batch.core.BatchStatus.FAILED,
                    explorer.getJobExecution(Long.parseLong(id)).getStatus());
            verifyNoInteractions(sportService);
        }
    }

    @Test
    void sportExportOnlyActorExportsAllFilteredPagesWithAllowedFields() {
        try (var validation = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var sportService = mock(com.sporthub.service.SportService.class);
            var adapter =
                    new com.sporthub.batch.sports.SportBatchResource(
                            sportService,
                            mock(com.sporthub.repository.SportRepository.class),
                            validation.getValidator());
            var actual =
                    new BatchService(
                            new BatchRegistry(List.of(adapter)),
                            access,
                            repository,
                            explorer,
                            tx,
                            new SyncTaskExecutor(),
                            ds,
                            gate,
                            reports);
            when(access.allows("admin", "CREATE_SPORT")).thenReturn(false);
            when(access.require("admin", "CREATE_SPORT"))
                    .thenThrow(new SecurityException("DENIED"));
            var config = actual.configuration("admin", "SPORT");
            assertEquals(false, config.get("importAllowed"));
            assertEquals(true, config.get("exportAllowed"));
            var response =
                    new com.sporthub.dto.response.SportResponse(
                            1L,
                            "=Sport",
                            null,
                            null,
                            15,
                            com.sporthub.enums.SportStatus.ACTIVE,
                            null,
                            null);
            when(sportService.getAllSports("pickle", 0, 100))
                    .thenReturn(
                            new org.springframework.data.domain.PageImpl<>(
                                    Collections.nCopies(100, response)));
            when(sportService.getAllSports("pickle", 1, 100))
                    .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(response)));
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            actual.export(
                                    "admin",
                                    "SPORT",
                                    Map.of(),
                                    List.of("id"),
                                    UUID.randomUUID().toString()));
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            actual.export(
                                    "admin",
                                    "SPORT",
                                    Map.of("status", "ACTIVE"),
                                    List.of("name"),
                                    UUID.randomUUID().toString()));
            String id =
                    actual.export(
                            "admin",
                            "SPORT",
                            Map.of("keyword", "pickle"),
                            List.of("name", "status"),
                            UUID.randomUUID().toString());
            var result = actual.detail("admin", Long.parseLong(id));
            assertEquals("COMPLETED", result.get("status"));
            assertEquals(101L, result.get("success"));
            String csv =
                    new String(
                            actual.download("admin", Long.parseLong(id)), StandardCharsets.UTF_8);
            assertEquals(102, csv.lines().count());
            assertTrue(csv.contains("'=Sport"));
            verify(sportService).getAllSports("pickle", 0, 100);
            verify(sportService).getAllSports("pickle", 1, 100);
            verify(sportService, never()).createSport(any());
        }
    }

    @Test
    void csvRowReportsRoundTripInOrderWithStableApiAliasAndNoDuplicateUnresolved() {
        reports.record(42L, 5, "SUCCESS", "COMMITTED");
        reports.record(42L, 2, "REJECTED", "INVALID_EMAIL");
        reports.unresolvedIfAbsent(42L, 3);
        reports.unresolvedIfAbsent(42L, 3);
        reports.unresolvedIfAbsent(42L, 5);
        var rows = reports.rows(42L);
        assertEquals(
                List.of(2, 3, 5),
                rows.stream().map(r -> ((Number) r.get("rowNumber")).intValue()).toList());
        assertEquals(Map.of("SUCCESS", 1L, "REJECTED", 1L, "UNRESOLVED", 1L), reports.counts(42L));
        assertEquals(
                3L,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM sporthub_batch_row_reports WHERE execution_id=42",
                        Long.class));
        assertThrows(
                org.springframework.dao.DuplicateKeyException.class,
                () -> reports.record(42L, 5, "SUCCESS", "COMMITTED"));
    }

    String run(BatchService.Preview p, String command) {
        return service.importRows("admin", "ACCOUNT", p.token(), p.digest(), command);
    }

    @Test
    void previewDetectsDuplicatesUsingResourceKeysWithoutReturningPasswords() {
        try (var validator = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var account =
                    new com.sporthub.batch.accounts.AccountBatchResource(
                            mock(com.sporthub.service.UserService.class),
                            mock(com.sporthub.repository.UserRepository.class),
                            validator.getValidator());
            var actual =
                    new BatchService(
                            new BatchRegistry(List.of(account)),
                            access,
                            repository,
                            explorer,
                            tx,
                            new SyncTaskExecutor(),
                            ds,
                            gate,
                            reports);
            byte[] input =
                    "username,email,fullName,password\nplayer01,a@example.test,A,Private123!\nPLAYER01,b@example.test,B,OtherPrivate123!\n"
                            .getBytes(StandardCharsets.UTF_8);
            var result = actual.preview("admin", "ACCOUNT", input);
            assertEquals(1, result.valid());
            assertEquals(1, result.invalid());
            assertTrue(result.errors().getFirst().codes().contains("DUPLICATE_IN_FILE"));
            assertFalse(result.toString().contains("Private"));
            for (byte b : input) assertEquals(0, b);
            assertEquals(
                    0L, jdbc.queryForObject("SELECT COUNT(*) FROM fixture_accounts", Long.class));
        }
    }

    @Test
    void realJobPersistsReportsProgressAndRedactsInputAcrossServiceRecreation() {
        var p = preview("newuser");
        assertFalse(p.toString().contains("PrivateInput"));
        assertFalse(p.rows().getFirst().values().containsKey("password"));
        String command = UUID.randomUUID().toString(), id = run(p, command);
        var detail = service.detail("admin", Long.parseLong(id));
        assertEquals("COMPLETED", detail.get("status"));
        assertEquals(1L, detail.get("success"));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM fixture_ranks", Long.class));
        assertFalse(
                explorer.getJobExecution(Long.parseLong(id))
                        .getJobParameters()
                        .toString()
                        .contains("PrivateInput"));
        assertEquals(id, run(p, command));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM fixture_accounts", Long.class));
        var fresh =
                new BatchService(
                        new BatchRegistry(List.of(resource)),
                        access,
                        repository,
                        explorer,
                        tx,
                        new SyncTaskExecutor(),
                        ds,
                        gate,
                        reports);
        assertEquals(1, fresh.history("admin", "ACCOUNT", 0).size());
        assertEquals(1L, fresh.detail("admin", Long.parseLong(id)).get("success"));
        assertThrows(
                RuntimeException.class,
                () -> fresh.importRows("admin", "ACCOUNT", p.token(), "altered", command));
        assertThrows(
                RuntimeException.class,
                () ->
                        fresh.importRows(
                                "admin",
                                "ACCOUNT",
                                p.token(),
                                p.digest(),
                                UUID.randomUUID().toString()));
    }

    @Test
    void businessFailureRollsBackAllFourWritesAndDoesNotReportSuccess() {
        doAnswer(
                        call -> {
                            for (String table :
                                    List.of(
                                            "fixture_accounts",
                                            "fixture_profiles",
                                            "fixture_roles",
                                            "fixture_ranks"))
                                jdbc.update("INSERT INTO " + table + "(name) VALUES('rollback')");
                            throw new IllegalStateException("private value must never escape");
                        })
                .when(resource)
                .write(anyList());
        var p = preview("rollback");
        var id = run(p, UUID.randomUUID().toString());
        var detail = service.detail("admin", Long.parseLong(id));
        assertEquals("FAILED", detail.get("status"));
        assertEquals(0L, detail.get("success"));
        for (String table :
                List.of("fixture_accounts", "fixture_profiles", "fixture_roles", "fixture_ranks"))
            assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class));
        assertFalse(
                explorer.getJobExecution(Long.parseLong(id))
                        .getAllFailureExceptions()
                        .toString()
                        .contains("private value"));
    }

    @Test
    void revokedWorkerGrantStopsBeforeBusinessWrites() {
        var p = preview("revoked");
        when(access.require("admin", "CREATE_USER"))
                .thenReturn(7L)
                .thenThrow(new SecurityException("revoked"));
        var id = run(p, UUID.randomUUID().toString());
        assertEquals(
                org.springframework.batch.core.BatchStatus.FAILED,
                explorer.getJobExecution(Long.parseLong(id)).getStatus());
        assertThrows(SecurityException.class, () -> service.detail("admin", Long.parseLong(id)));
        verify(resource, never()).write(anyList());
    }

    @Test
    void artifactAuthorizationAndExpirationAreIndependent() {
        when(resource.exportPage(anyMap(), eq(0), eq(100)))
                .thenReturn(List.of(Map.of("username", "=formula")));
        var id =
                service.export(
                        "admin",
                        "ACCOUNT",
                        Map.of(),
                        List.of("username"),
                        UUID.randomUUID().toString());
        String output =
                new String(service.download("admin", Long.parseLong(id)), StandardCharsets.UTF_8);
        assertTrue(output.contains("'=formula"));
        when(access.require(eq("other"), anyString())).thenReturn(8L);
        assertThrows(SecurityException.class, () -> service.download("other", Long.parseLong(id)));
        jdbc.update(
                "UPDATE sporthub_batch_artifacts SET expires_at=?",
                java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(1)));
        assertThrows(RuntimeException.class, () -> service.download("admin", Long.parseLong(id)));
        reports.expire();
        assertEquals(
                0L,
                jdbc.queryForObject("SELECT COUNT(*) FROM sporthub_batch_artifacts", Long.class));
        assertNotNull(explorer.getJobExecution(Long.parseLong(id)));
    }

    @Test
    void interruptedQueuedJobKeepsIdentityAndCommittedCountsWithoutRestart() {
        var held = new java.util.concurrent.atomic.AtomicReference<Runnable>();
        var queued =
                new BatchService(
                        new BatchRegistry(List.of(resource)),
                        access,
                        repository,
                        explorer,
                        tx,
                        held::set,
                        ds,
                        gate,
                        reports);
        var p =
                queued.preview(
                        "admin",
                        "ACCOUNT",
                        "username,email,fullName,password\nqueued,a@example.test,A,Private123!\n"
                                .getBytes(StandardCharsets.UTF_8));
        String command = UUID.randomUUID().toString(),
                id = queued.importRows("admin", "ACCOUNT", p.token(), p.digest(), command);
        var afterRestart =
                new BatchService(
                        new BatchRegistry(List.of(resource)),
                        access,
                        repository,
                        explorer,
                        tx,
                        new SyncTaskExecutor(),
                        ds,
                        gate,
                        reports);
        var detail = afterRestart.detail("admin", Long.parseLong(id));
        assertEquals(0L, detail.get("success"));
        assertEquals(true, detail.get("reconciliationRequired"));
        assertEquals(false, detail.get("restartable"));
        assertEquals(
                id, afterRestart.importRows("admin", "ACCOUNT", p.token(), p.digest(), command));
        verify(resource, never()).write(anyList());
    }

    @Test
    void distinctServiceInstancesCannotRunDuplicateCommandTwice() throws Exception {
        var other =
                new BatchService(
                        new BatchRegistry(List.of(resource)),
                        access,
                        repository,
                        explorer,
                        tx,
                        new SyncTaskExecutor(),
                        ds,
                        gate,
                        reports);
        byte[] bytes =
                "username,email,fullName,password\nconcurrent,a@example.test,A,Private123!\n"
                        .getBytes(StandardCharsets.UTF_8);
        var first = service.preview("admin", "ACCOUNT", bytes.clone());
        var second = other.preview("admin", "ACCOUNT", bytes.clone());
        String command = UUID.randomUUID().toString();
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a =
                    pool.submit(
                            () -> {
                                start.await();
                                try {
                                    return service.importRows(
                                            "admin",
                                            "ACCOUNT",
                                            first.token(),
                                            first.digest(),
                                            command);
                                } catch (
                                        org.springframework.web.server.ResponseStatusException
                                                conflict) {
                                    assertEquals(409, conflict.getStatusCode().value());
                                    return "CONFLICT";
                                }
                            });
            var b =
                    pool.submit(
                            () -> {
                                start.await();
                                try {
                                    return other.importRows(
                                            "admin",
                                            "ACCOUNT",
                                            second.token(),
                                            second.digest(),
                                            command);
                                } catch (
                                        org.springframework.web.server.ResponseStatusException
                                                conflict) {
                                    assertEquals(409, conflict.getStatusCode().value());
                                    return "CONFLICT";
                                }
                            });
            start.countDown();
            var ids =
                    List.of(
                            a.get(15, java.util.concurrent.TimeUnit.SECONDS),
                            b.get(15, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(ids.stream().anyMatch(id -> !id.equals("CONFLICT")));
            assertEquals(
                    1L, jdbc.queryForObject("SELECT COUNT(*) FROM fixture_accounts", Long.class));
            assertEquals(
                    1L, jdbc.queryForObject("SELECT COUNT(*) FROM BATCH_JOB_INSTANCE", Long.class));
        } finally {
            pool.shutdownNow();
        }
    }
}
