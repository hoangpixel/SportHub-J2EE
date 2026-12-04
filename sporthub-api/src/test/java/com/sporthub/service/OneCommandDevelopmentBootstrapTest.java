package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.config.*;
import com.sporthub.constant.*;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.seeder.*;
import jakarta.persistence.EntityManager;
import jakarta.validation.Validator;
import java.sql.*;
import java.time.LocalTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.flywaydb.core.*;
import org.flywaydb.core.api.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

class OneCommandDevelopmentBootstrapTest {
    static final String URL = "jdbc:mysql://localhost:3306/" + LocalDevelopmentTargetGuard.SCHEMA;

    static MockEnvironment environment() {
        var env =
                new MockEnvironment()
                        .withProperty("spring.datasource.url", URL)
                        .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                        .withProperty("spring.flyway.enabled", "true");
        env.setActiveProfiles("local-e2e");
        return env;
    }

    static DataSource datasource(String uuid) throws Exception {
        var ds = mock(DataSource.class);
        var c = mock(Connection.class);
        var metadata = mock(DatabaseMetaData.class);
        var s = mock(Statement.class);
        var r = mock(ResultSet.class);
        when(ds.getConnection()).thenReturn(c);
        when(c.getMetaData()).thenReturn(metadata);
        when(metadata.getURL()).thenReturn(URL);
        when(c.createStatement()).thenReturn(s);
        when(s.executeQuery(anyString())).thenReturn(r);
        when(r.next()).thenReturn(true);
        when(r.getString(1)).thenReturn("8.0.46");
        when(r.getInt(2)).thenReturn(3306);
        when(r.getString(3)).thenReturn(uuid);
        when(r.getString(4)).thenReturn(LocalDevelopmentTargetGuard.SCHEMA);
        when(r.getString(5)).thenReturn("utf8mb4");
        when(r.getString(6)).thenReturn("utf8mb4_0900_ai_ci");
        return ds;
    }

    @Test
    void freshAdminHasFullCatalogAndOtherRolesHaveNoSeasonOrRankReadGrants() {
        var f = new Defaults();
        f.database.run();
        assertEquals(48, Permissions.CATALOG.size());
        assertEquals(48, new HashSet<>(Permissions.CATALOG).size());
        assertEquals(48, f.permissions.size());
        assertTrue(
                f.permissions.values().stream().allMatch(p -> p.getId() != null && p.getId() > 0));
        assertTrue(f.permissions.containsKey(Permissions.MANAGE_RANK_SEASONS));
        assertTrue(f.permissions.containsKey(Permissions.FINALIZE_RANK_SEASONS));
        assertTrue(
                f.links.stream()
                        .filter(l -> !Roles.ADMIN.equals(l.getRole().getName()))
                        .noneMatch(
                                l ->
                                        Permissions.EXPLICIT_GRANT_ONLY.contains(
                                                        l.getPermission().getCode())
                                                || Permissions.VIEW_USER_SPORT_RANKS.equals(
                                                        l.getPermission().getCode())));
        assertEquals(Set.of("USER", "ADMIN", "OWNER", "STAFF"), f.roles.keySet());
        assertEquals(
                48,
                f.links.stream().filter(l -> Roles.ADMIN.equals(l.getRole().getName())).count());
        assertEquals(
                new HashSet<>(Permissions.CATALOG),
                f.links.stream()
                        .filter(l -> Roles.ADMIN.equals(l.getRole().getName()))
                        .map(l -> l.getPermission().getCode())
                        .collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void secondAndThirdStartupKeepIdsDescriptionsPasswordsOutOfScopeAndCustomizedEmptyGrants() {
        var f = new Defaults();
        f.database.run();
        f.times.run();
        var ids = f.permissions.values().stream().map(Permission::getId).sorted().toList();
        var permission = f.permissions.get(Permissions.CREATE_TEAM);
        permission.setDescription("Operator edited description");
        f.links.removeIf(l -> Roles.USER.equals(l.getRole().getName()));
        f.links.removeIf(
                l ->
                        Roles.ADMIN.equals(l.getRole().getName())
                                && Permissions.MANAGE_TEAMS.equals(l.getPermission().getCode()));
        int links = f.links.size();
        var sport = f.sports.values().iterator().next();
        sport.setDescription("Operator edited sport");
        var slot = f.slots.values().iterator().next();
        slot.setStatus("INACTIVE");
        clearInvocations(
                f.permissionRepository, f.rolePermissions, f.sportRepository, f.slotRepository);
        f.database.run();
        f.times.run();
        f.database.run();
        f.times.run();
        assertEquals(ids, f.permissions.values().stream().map(Permission::getId).sorted().toList());
        assertEquals("Operator edited description", permission.getDescription());
        assertEquals(links, f.links.size());
        assertEquals(6, f.sports.size());
        assertEquals(17, f.slots.size());
        assertEquals("Operator edited sport", sport.getDescription());
        assertEquals("INACTIVE", slot.getStatus());
        verify(f.permissionRepository, never()).save(any());
        verify(f.rolePermissions, never()).save(any());
        verify(f.sportRepository, never()).save(any());
        verify(f.slotRepository, never()).save(any());
    }

    @Test
    void wrongTargetProfileOrLiveUuidRejectAndConfigFailurePrecedesDatasourceInstantiation()
            throws Exception {
        var env = environment();
        var ds = mock(DataSource.class);
        env.setProperty("spring.datasource.url", "jdbc:mysql://localhost:3306/unapproved");
        assertThrows(
                IllegalStateException.class, () -> LocalDevelopmentTargetGuard.verify(env, ds));
        verifyNoInteractions(ds);
        var production = environment();
        production.setActiveProfiles("dev", "prod");
        assertThrows(
                IllegalStateException.class,
                () -> LocalDevelopmentTargetGuard.verify(production, ds));
        assertThrows(
                IllegalStateException.class,
                () -> LocalDevelopmentTargetGuard.verify(environment(), datasource("wrong-uuid")));
        var created = new AtomicBoolean();
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("dev");
            context.getEnvironment()
                    .getPropertySources()
                    .addFirst(
                            new org.springframework.core.env.MapPropertySource(
                                    "test",
                                    Map.of(
                                            "spring.datasource.url",
                                            "jdbc:mysql://localhost:3306/unapproved",
                                            "spring.jpa.hibernate.ddl-auto",
                                            "validate",
                                            "spring.flyway.enabled",
                                            "true")));
            context.registerBean(
                    DataSource.class,
                    () -> {
                        created.set(true);
                        throw new AssertionError("Must reject before DataSource");
                    });
            context.register(SafeFlywayConfiguration.class);
            var failure = assertThrows(Exception.class, context::refresh);
            String chain = "";
            for (Throwable t = failure; t != null; t = t.getCause()) chain += t.getMessage();
            assertTrue(chain.contains("Use developer-owned sporthub_dev_* schema"), chain);
            assertFalse(created.get());
        }
    }

    @Test
    void startupOrderRemainsButOwnerOrOtherProfileCannotAutomaticallySeedAccounts()
            throws Exception {
        assertEquals(1, DatabaseSeeder.class.getAnnotation(Order.class).value());
        assertEquals(3, TimeSlotSeeder.class.getAnnotation(Order.class).value());
        assertEquals(4, LocalDemoAccountStartup.class.getAnnotation(Order.class).value());
        var env = environment().withProperty("app.demo-accounts.enabled", "true");
        var ds = mock(DataSource.class);
        var manager = mock(PlatformTransactionManager.class);
        var encoder = mock(PasswordEncoder.class);
        var validator = mock(Validator.class);
        try (var constructed = mockConstruction(DevelopmentDemoAccountSeeder.class)) {
            new LocalDemoAccountStartup(
                            env,
                            ds,
                            manager,
                            encoder,
                            validator,
                            mock(AccountRankInitialization.class))
                    .run();
            assertTrue(constructed.constructed().isEmpty());
            verifyNoInteractions(ds, manager, encoder, validator);
        }
    }

    @Test
    void bootMigrationStrategyAllowsOnlyOriginalV1V4AndCallsOneEngine() throws Exception {
        var env = environment();
        var ds = datasource(LocalDevelopmentTargetGuard.SERVER_UUID);
        var fresh = mock(FreshE2eGuard.class);
        var flyway = mock(Flyway.class);
        var info = mock(MigrationInfoService.class);
        var config = mock(org.flywaydb.core.api.configuration.Configuration.class);
        when(config.getDataSource()).thenReturn(ds);
        when(config.isCleanDisabled()).thenReturn(true);
        when(config.isValidateOnMigrate()).thenReturn(true);
        when(config.getTarget()).thenReturn(MigrationVersion.fromVersion("4"));
        when(config.getSchemas()).thenReturn(new String[0]);
        when(config.getTable()).thenReturn("flyway_schema_history");
        when(config.getLocations())
                .thenReturn(new Location[] {new Location("classpath:db/migration")});
        var selected = new org.flywaydb.core.api.configuration.FluentConfiguration();
        com.sporthub.config.RuntimeMigrationSelection.customize(env, selected);
        when(config.getResourceProvider()).thenReturn(selected.getResourceProvider());
        when(config.getJavaMigrations()).thenReturn(selected.getJavaMigrations());
        when(config.getCallbacks()).thenReturn(selected.getCallbacks());
        when(config.isSkipDefaultCallbacks()).thenReturn(true);
        when(config.getJavaMigrationClassProvider())
                .thenReturn(selected.getJavaMigrationClassProvider());
        when(config.getResolvers()).thenReturn(selected.getResolvers());
        when(flyway.getConfiguration()).thenReturn(config);
        when(flyway.info()).thenReturn(info);
        String[] scripts = {
            "V1__core_schema.sql",
            "V2__password_reset.sql",
            "V3__venue_court_schedule.sql",
            "V4__court_reservations.sql",
            "V5__team_membership.sql",
            "V6__tournament_management.sql",
            "V7__tournament_default_courts.sql"
        };
        var migrations = new MigrationInfo[7];
        var sources = com.sporthub.config.RuntimeMigrationManifest.all(env);
        for (int n = 0; n < 7; n++) {
            migrations[n] = mock(MigrationInfo.class);
            when(migrations[n].getChecksum())
                    .thenReturn(
                            MembershipMigrationManifest.checksum(
                                    scripts[n], sources.get(scripts[n])));
            when(migrations[n].getVersion())
                    .thenReturn(MigrationVersion.fromVersion(Integer.toString(n + 1)));
            when(migrations[n].getScript()).thenReturn(scripts[n]);
        }
        when(info.all()).thenReturn(migrations);
        when(info.applied()).thenReturn(Arrays.copyOf(migrations, 4));
        FlywayMigrationStrategy strategy =
                ReflectionTestUtils.invokeMethod(
                        new SafeFlywayConfiguration(), "safeMigrationStrategy", fresh, ds, env);
        strategy.migrate(flyway);
        var order = inOrder(fresh, flyway);
        order.verify(fresh).verify();
        order.verify(flyway).migrate();
        order.verify(flyway).validate();
        clearInvocations(flyway);
        when(info.all()).thenReturn(Arrays.copyOf(migrations, 8));
        assertThrows(IllegalStateException.class, () -> strategy.migrate(flyway));
        verify(flyway, never()).migrate();
    }

    @Test
    void originalMigrationBytesRemainPinnedAndDemoSpecificationsContainExactlyTwentyThreeAccounts()
            throws Exception {
        var expected =
                Map.of(
                        "V1__core_schema.sql",
                        "4fab3c5795909fde576d00e75f5d48a3807cf56daa69ae91b5c3d75714eb63b0",
                        "V2__password_reset.sql",
                        "055d560069d87927fd0b9be650e6f4d5d1fa7b33a131aa01007443361a6353a5",
                        "V3__venue_court_schedule.sql",
                        "5ff33244dc2799703dd01dff44e4f676b06f90fabba6bd7b8d606e81d69f4d4e",
                        "V4__court_reservations.sql",
                        "502754de8c7fa45eb5bac3af539dc799ed3a293bd478681f31a1aa8bb62ee6fc");
        for (var entry : expected.entrySet())
            try (var stream =
                    getClass()
                            .getClassLoader()
                            .getResourceAsStream("db/migration/" + entry.getKey())) {
                assertNotNull(stream);
                assertEquals(
                        entry.getValue(),
                        HexFormat.of()
                                .formatHex(
                                        java.security.MessageDigest.getInstance("SHA-256")
                                                .digest(stream.readAllBytes())));
            }
        var specs = DevelopmentDemoAccounts.accounts();
        assertEquals(23, specs.size());
        assertEquals(20, specs.stream().filter(s -> s.role().equals("USER")).count());
        assertEquals(
                Set.of("ADMIN", "OWNER", "STAFF"),
                new HashSet<>(
                        specs.subList(20, 23).stream()
                                .map(DevelopmentDemoAccounts.Specification::role)
                                .toList()));
    }

    static class Defaults {
        final RoleRepository roleRepository = mock(RoleRepository.class);
        final PermissionRepository permissionRepository = mock(PermissionRepository.class);
        final RolePermissionRepository rolePermissions = mock(RolePermissionRepository.class);
        final SportRepository sportRepository = mock(SportRepository.class);
        final TimeSlotRepository slotRepository = mock(TimeSlotRepository.class);
        final FreshE2eGuard guard = mock(FreshE2eGuard.class);
        final Map<String, Role> roles = new LinkedHashMap<>();
        final Map<String, Permission> permissions = new LinkedHashMap<>();
        final List<RolePermission> links = new ArrayList<>();
        final Map<String, Sport> sports = new LinkedHashMap<>();
        final Map<String, TimeSlot> slots = new LinkedHashMap<>();
        final DatabaseSeeder database;
        final TimeSlotSeeder times;

        Defaults() {
            when(roleRepository.findByName(anyString()))
                    .thenAnswer(c -> Optional.ofNullable(roles.get(c.getArgument(0))));
            doAnswer(
                            c -> {
                                Role r = c.getArgument(0);
                                r.setId((long) roles.size() + 1);
                                roles.put(r.getName(), r);
                                return r;
                            })
                    .when(roleRepository)
                    .save(any());
            when(permissionRepository.findByCode(anyString()))
                    .thenAnswer(c -> Optional.ofNullable(permissions.get(c.getArgument(0))));
            doAnswer(
                            c -> {
                                Permission r = c.getArgument(0);
                                r.setId((long) permissions.size() + 1);
                                permissions.put(r.getCode(), r);
                                return r;
                            })
                    .when(permissionRepository)
                    .save(any());
            when(rolePermissions.findByRole_Id(anyLong()))
                    .thenAnswer(
                            c ->
                                    links.stream()
                                            .filter(
                                                    l ->
                                                            l.getRole()
                                                                    .getId()
                                                                    .equals(c.getArgument(0)))
                                            .toList());
            when(rolePermissions.existsByRole_IdAndPermission_Id(anyLong(), anyLong()))
                    .thenAnswer(
                            c ->
                                    links.stream()
                                            .anyMatch(
                                                    l ->
                                                            l.getRole()
                                                                            .getId()
                                                                            .equals(
                                                                                    c.getArgument(
                                                                                            0))
                                                                    && l.getPermission()
                                                                            .getId()
                                                                            .equals(
                                                                                    c.getArgument(
                                                                                            1))));
            doAnswer(
                            c -> {
                                links.add(c.getArgument(0));
                                return c.getArgument(0);
                            })
                    .when(rolePermissions)
                    .save(any());
            when(sportRepository.findByNameIgnoreCase(anyString()))
                    .thenAnswer(
                            c ->
                                    Optional.ofNullable(
                                            sports.get(
                                                    ((String) c.getArgument(0))
                                                            .toLowerCase(Locale.ROOT))));
            doAnswer(
                            c -> {
                                Sport r = c.getArgument(0);
                                r.setId((long) sports.size() + 1);
                                sports.put(r.getName().toLowerCase(Locale.ROOT), r);
                                return r;
                            })
                    .when(sportRepository)
                    .save(any());
            when(slotRepository.findByStartTimeAndEndTime(any(), any()))
                    .thenAnswer(
                            c ->
                                    Optional.ofNullable(
                                            slots.get(c.getArgument(0) + "/" + c.getArgument(1))));
            when(slotRepository.count()).thenAnswer(c -> (long) slots.size());
            doAnswer(
                            c -> {
                                TimeSlot r = c.getArgument(0);
                                r.setId((long) slots.size() + 1);
                                slots.put(r.getStartTime() + "/" + r.getEndTime(), r);
                                return r;
                            })
                    .when(slotRepository)
                    .save(any());
            database =
                    new DatabaseSeeder(
                            guard,
                            new RoleSeeder(roleRepository),
                            new PermissionSeeder(
                                    permissionRepository, roleRepository, rolePermissions),
                            new DevelopmentSeeder(sportRepository));
            times = new TimeSlotSeeder(guard, slotRepository);
        }
    }
}
