package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.config.PasswordConfig;
import com.sporthub.entity.*;
import com.sporthub.seeder.DevelopmentDemoAccounts;
import com.sporthub.seeder.DevelopmentDemoAccountSeeder;
import jakarta.persistence.*;
import jakarta.validation.*;
import java.util.*;
import org.hibernate.Session;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

class DevelopmentDemoAccountSeederOfflineTest {
    static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    static final Validator VALIDATOR = FACTORY.getValidator();

    @AfterAll
    static void close() {
        FACTORY.close();
    }

    static String configuredInput() {
        var b = new StringBuilder();
        for (int i = 1; i <= 8; i++) b.append(i);
        return b.toString();
    }

    static List<Role> roles() {
        var result = new ArrayList<Role>();
        long id = 1;
        for (String n : List.of("USER", "ADMIN", "OWNER", "STAFF")) {
            var r = new Role();
            r.setId(id++);
            r.setName(n);
            result.add(r);
        }
        return result;
    }

    static class Encoding implements PasswordEncoder {
        final PasswordEncoder delegate = new PasswordConfig().passwordEncoder();
        int count;
        boolean sameInput = true;

        @Override
        public String encode(CharSequence raw) {
            count++;
            sameInput &= configuredInput().contentEquals(raw);
            return delegate.encode(raw);
        }

        @Override
        public boolean matches(CharSequence raw, String hash) {
            return delegate.matches(raw, hash);
        }
    }

    static User existing(DevelopmentDemoAccounts.Specification spec, Role role, long id) {
        var u = new User();
        u.setId(id);
        u.setUsername(spec.username());
        u.setEmail(spec.email());
        u.setPasswordHash("previous-owner-controlled-hash");
        var profile = new UserProfile();
        profile.setUser(u);
        profile.setFullName(spec.fullName());
        u.setProfile(profile);
        var link = new UserRole();
        link.setUser(u);
        link.setRole(role);
        link.setId(new UserRoleId(id, role.getId()));
        u.getUserRoles().add(link);
        return u;
    }

    @Test
    void exactTwentyThreeIdentitiesAndCanonicalRoleDistribution() throws Exception {
        var specs = DevelopmentDemoAccounts.accounts();
        String canonical =
                String.join(
                        "\n",
                        specs.stream()
                                .map(
                                        a ->
                                                String.join(
                                                        "\t",
                                                        a.username(),
                                                        a.email(),
                                                        a.fullName(),
                                                        a.role()))
                                .toList());
        assertEquals(
                "b6052d1abda3da741c51d6bf02ca081668b9f9e9e9a68fa93c418c2b24634d42",
                HexFormat.of()
                        .formatHex(
                                java.security.MessageDigest.getInstance("SHA-256")
                                        .digest(
                                                canonical.getBytes(
                                                        java.nio.charset.StandardCharsets.UTF_8))));
        assertEquals(23, specs.size());
        assertEquals(
                23,
                specs.stream()
                        .map(DevelopmentDemoAccounts.Specification::username)
                        .distinct()
                        .count());
        for (int i = 0; i < 20; i++) {
            String name = String.format(Locale.ROOT, "user%02d", i + 1);
            assertEquals(name, specs.get(i).username());
            assertEquals(name + "@example.com", specs.get(i).email());
            assertEquals("USER", specs.get(i).role());
        }
        assertEquals(
                List.of("ADMIN", "OWNER", "STAFF"),
                specs.subList(20, 23).stream()
                        .map(DevelopmentDemoAccounts.Specification::role)
                        .toList());
        assertTrue(specs.stream().allMatch(s -> s.email().equals(s.username() + "@example.com")));
        assertTrue(specs.stream().allMatch(s -> !s.fullName().isBlank()));
        assertThrows(UnsupportedOperationException.class, () -> specs.clear());
    }

    @Test
    void existingCompatibleBatchPreservesEveryHashIdentityProfileAndRoleWithoutEncoding() {
        var roles = roles();
        var users = new ArrayList<User>();
        long id = 1;
        for (var s : DevelopmentDemoAccounts.accounts())
            users.add(
                    existing(
                            s,
                            roles.stream()
                                    .filter(r -> r.getName().equals(s.role()))
                                    .findFirst()
                                    .orElseThrow(),
                            id++));
        var encoder = new Encoding();
        var hashes = users.stream().map(User::getPasswordHash).toList();
        var profiles = users.stream().map(User::getProfile).toList();
        assertTrue(
                DevelopmentDemoAccounts.buildMissing(
                                users, roles, configuredInput(), encoder, VALIDATOR)
                        .isEmpty());
        assertEquals(0, encoder.count);
        assertEquals(hashes, users.stream().map(User::getPasswordHash).toList());
        assertEquals(profiles, users.stream().map(User::getProfile).toList());
        users.getFirst().getProfile().setFullName("Changed by owner");
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentDemoAccounts.buildMissing(
                                users, roles, configuredInput(), encoder, VALIDATOR));
        assertEquals(0, encoder.count);
    }

    @Test
    void caseInsensitiveUsernameEmailAndAmbiguousIdentityConflictsBeforeAnyEncoding() {
        var roles = roles();
        var spec = DevelopmentDemoAccounts.accounts().getLast();
        var user = existing(spec, roles.getLast(), 7);
        var encoder = new Encoding();
        user.setEmail("occupied@example.invalid");
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentDemoAccounts.buildMissing(
                                List.of(user), roles, configuredInput(), encoder, VALIDATOR));
        user.setEmail(spec.email().toUpperCase(Locale.ROOT));
        user.setUsername("other-account");
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentDemoAccounts.buildMissing(
                                List.of(user), roles, configuredInput(), encoder, VALIDATOR));
        user.setUsername(spec.username().toUpperCase(Locale.ROOT));
        var duplicate = existing(spec, roles.getLast(), 8);
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentDemoAccounts.buildMissing(
                                List.of(user, duplicate),
                                roles,
                                configuredInput(),
                                encoder,
                                VALIDATOR));
        assertEquals(0, encoder.count);
    }

    @Test
    void unavailableOrAmbiguousCanonicalRolesFailClosedAndPasswordPolicyIsNotWeakened() {
        var missingRoles = roles();
        var encoder = new Encoding();
        missingRoles.removeLast();
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentDemoAccounts.buildMissing(
                                List.of(), missingRoles, configuredInput(), encoder, VALIDATOR));
        var roles = roles();
        var ambiguous = new Role();
        ambiguous.setId(99L);
        ambiguous.setName("admin");
        roles.add(ambiguous);
        var finalRoles = roles;
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentDemoAccounts.buildMissing(
                                List.of(), finalRoles, configuredInput(), encoder, VALIDATOR));
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentDemoAccounts.buildMissing(
                                List.of(), roles(), "x".repeat(7), encoder, VALIDATOR));
        assertEquals(0, encoder.count);
        assertTrue(
                VALIDATOR
                        .validateValue(
                                com.sporthub.dto.request.RegisterRequest.class,
                                "password",
                                configuredInput())
                        .isEmpty());
    }

    @Test
    void defaultDryRunMissingConsentProfileOrTargetNeverTouchesDatabase() {
        var f = new Fixture();
        assertEquals("DISABLED_NO_DATABASE_ACCESS", f.seed.execute().mode());
        f.env.withProperty(f.key("enabled"), "true");
        assertEquals("DISABLED_NO_DATABASE_ACCESS", f.seed.execute().mode());
        f.env.withProperty(f.key("dry-run"), "false");
        assertThrows(IllegalStateException.class, () -> f.seed.execute());
        f.approve();
        f.env.setActiveProfiles("dev", "prod");
        assertThrows(IllegalStateException.class, () -> f.seed.execute());
        f.env.setActiveProfiles("dev");
        f.env.setProperty(f.key("approved-schema"), "existing_application");
        assertThrows(IllegalStateException.class, () -> f.seed.execute());
        f.env.setProperty(f.key("approved-schema"), "sporthub_demo_acceptance_2026");
        assertThrows(IllegalStateException.class, () -> f.seed.execute());
        verifyNoInteractions(f.em, f.tx);
        assertEquals(0, f.encoder.count);
        assertFalse(
                org.springframework.boot.CommandLineRunner.class.isAssignableFrom(
                        DevelopmentDemoAccountSeeder.class));
        assertFalse(
                DevelopmentDemoAccountSeeder.class.isAnnotationPresent(
                        org.springframework.stereotype.Component.class));
    }

    @Test
    void allNewAccountsUseSameConfiguredInputIndependentBcryptHashesAndAtomicRoleProfileCreation() {
        var f = new Fixture();
        f.approve();
        var result = f.seed.execute();
        assertTrue(f.committed);
        assertEquals("COMMITTED", result.mode());
        assertEquals(23, result.created().size());
        assertTrue(result.skipped().isEmpty());
        assertEquals(42, f.ranks.size());
        var order = inOrder(f.rankInitialization, f.em);
        order.verify(f.rankInitialization).prepare();
        order.verify(f.em).createQuery(startsWith("select u from User"), eq(User.class));
        assertEquals(23, f.encoder.count);
        assertTrue(f.encoder.sameInput);
        assertEquals(23, f.users.size());
        assertEquals(23, f.links.size());
        assertEquals(23, f.users.stream().map(User::getPasswordHash).distinct().count());
        for (var u : f.users) {
            assertTrue(f.encoder.matches(configuredInput(), u.getPasswordHash()));
            assertSame(u, u.getProfile().getUser());
            assertEquals(1, u.getUserRoles().size());
            assertSame(u, u.getUserRoles().getFirst().getUser());
            assertNotNull(u.getId());
        }
        var failure = new Fixture();
        failure.approve();
        failure.failAudit = true;
        assertThrows(IllegalStateException.class, () -> failure.seed.execute());
        assertEquals(1, failure.users.size());
        verify(failure.tx).rollback(any());
        assertFalse(failure.committed);

        var wrong = new Fixture();
        wrong.approve();
        wrong.liveSchema = "other_database";
        assertThrows(IllegalStateException.class, () -> wrong.seed.execute());
        verify(wrong.em, never()).persist(any());
    }

    @Test
    void repeatSeederCreatesOnlyMissingRanksPreservingAllAccountDataAndNonzeroRating() {
        var f = new Fixture();
        f.approve();
        f.seed.execute();
        assertEquals(42, f.ranks.size());
        var hashes = f.users.stream().map(User::getPasswordHash).toList();
        var profiles = f.users.stream().map(User::getProfile).toList();
        var links = List.copyOf(f.links);
        var nonzero =
                new com.sporthub.domain.ranking.RankCreationPolicy.Rank(
                        1, 1, 1, -351, "IRON", 9, 2, 6, 1);
        f.ranks.put("1:1", nonzero);
        f.ranks.remove("1:3");
        var second = f.seed.execute();
        assertTrue(second.created().isEmpty());
        assertEquals(23, second.skipped().size());
        assertEquals(42, f.ranks.size());
        assertSame(nonzero, f.ranks.get("1:1"));
        assertEquals(hashes, f.users.stream().map(User::getPasswordHash).toList());
        assertEquals(profiles, f.users.stream().map(User::getProfile).toList());
        assertEquals(links, f.links);
        assertEquals(23, f.encoder.count);
        verify(f.rankScope, times(42)).initialize(any(User.class));
        verify(f.tx, times(2)).commit(any());
    }

    @Test
    void rankFailureNeverReportsSeederCommitted() {
        var f = new Fixture();
        f.approve();
        doThrow(new IllegalStateException("injected Rank failure"))
                .when(f.rankScope)
                .initialize(any());
        assertThrows(IllegalStateException.class, () -> f.seed.execute());
        verify(f.tx).rollback(any());
        verify(f.tx, never()).commit(any());
        assertFalse(f.committed);
    }

    @Test
    void athleteScopeIsCanonicalActiveDemoUserOrOwnerOnly() {
        var canonical = roles();
        long id = 1;
        int eligible = 0;
        for (var s : DevelopmentDemoAccounts.accounts()) {
            var u =
                    existing(
                            s,
                            canonical.stream()
                                    .filter(r -> s.role().equals(r.getName()))
                                    .findFirst()
                                    .orElseThrow(),
                            id++);
            boolean plays = Set.of("USER", "OWNER").contains(s.role());
            assertEquals(plays, DevelopmentDemoAccounts.initializesRank(u));
            if (plays) eligible++;
            u.setStatus(com.sporthub.enums.UserStatus.INACTIVE);
            assertFalse(DevelopmentDemoAccounts.initializesRank(u));
        }
        assertEquals(21, eligible);
        var outsider =
                existing(
                        new DevelopmentDemoAccounts.Specification(
                                "external", "external@example.com", "External", "USER"),
                        canonical.getFirst(),
                        99);
        assertFalse(DevelopmentDemoAccounts.initializesRank(outsider));
    }

    @Test
    void backfillExistingAccountsAndPartialSportsPreservesPositiveEloAndCounters() {
        var f = new Fixture();
        f.approve();
        long id = 1;
        var canonical = roles();
        for (var spec : DevelopmentDemoAccounts.accounts())
            f.users.add(
                    existing(
                            spec,
                            canonical.stream()
                                    .filter(r -> spec.role().equals(r.getName()))
                                    .findFirst()
                                    .orElseThrow(),
                            id++));
        var nonzero =
                new com.sporthub.domain.ranking.RankCreationPolicy.Rank(
                        90, 1, 1, 450, EloPolicy.tier(450), 10, 4, 5, 1);
        f.ranks.put("1:1", nonzero);
        var before =
                f.users.stream()
                        .map(
                                u ->
                                        List.of(
                                                u.getId(),
                                                u.getPasswordHash(),
                                                u.getProfile(),
                                                u.getUserRoles().getFirst()))
                        .toList();
        var first = f.seed.execute();
        assertTrue(first.created().isEmpty());
        assertEquals(42, f.ranks.size());
        assertSame(nonzero, f.ranks.get("1:1"));
        for (var rank : f.ranks.values())
            if (rank != nonzero) {
                assertEquals(0, rank.ratingPoints());
                assertEquals(EloPolicy.tier(0), rank.rankTier());
                assertEquals(0, rank.rankedMatches());
                assertEquals(0, rank.wins());
                assertEquals(0, rank.losses());
                assertEquals(0, rank.draws());
            }
        var saved = new HashMap<>(f.ranks);
        f.seed.execute();
        assertEquals(saved, f.ranks);
        assertEquals(
                before,
                f.users.stream()
                        .map(
                                u ->
                                        List.of(
                                                u.getId(),
                                                u.getPasswordHash(),
                                                u.getProfile(),
                                                u.getUserRoles().getFirst()))
                        .toList());
        assertEquals(0, f.encoder.count);
        verify(f.em, never()).persist(any());
    }

    @Test
    void teamV14StartupActuallyBackfillsWhenAll23AccountsAlreadyExist() throws Exception {
        var f = new Fixture();
        f.approve();
        f.env.withProperty("DB_AUTO_MIGRATE_V13", "true")
                .withProperty("TEAM_RANK_RUNTIME_ENABLED", "true")
                .withProperty("app.demo-accounts.enabled", "true");
        var canonical = roles();
        long id = 1;
        for (var spec : DevelopmentDemoAccounts.accounts())
            f.users.add(
                    existing(
                            spec,
                            canonical.stream()
                                    .filter(r -> spec.role().equals(r.getName()))
                                    .findFirst()
                                    .orElseThrow(),
                            id++));
        var ds = mock(javax.sql.DataSource.class);
        var target =
                new com.sporthub.config.PortableDevelopmentGuard.Target(
                        "jdbc:mysql://localhost:3306/" + f.liveSchema, f.liveSchema, 3306);
        var runner =
                new com.sporthub.seeder.LocalDemoAccountStartup(
                        f.env, ds, f.tx, f.encoder, VALIDATOR, f.rankInitialization);
        org.springframework.test.util.ReflectionTestUtils.setField(runner, "em", f.em);
        try (var portable =
                        mockStatic(
                                com.sporthub.config.PortableDevelopmentGuard.class,
                                i ->
                                        Set.of("configured", "connection", "verifyV11DemoAccounts")
                                                        .contains(i.getMethod().getName())
                                                ? null
                                                : i.callRealMethod());
                var queries =
                        mockConstruction(
                                JdbcTemplate.class,
                                (q, c) ->
                                        when(q.queryForObject("SELECT @@server_uuid", String.class))
                                                .thenReturn(
                                                        "00000000-0000-0000-0000-000000000001"))) {
            portable.when(() -> com.sporthub.config.PortableDevelopmentGuard.configured(any()))
                    .thenReturn(target);
            portable.when(
                            () ->
                                    com.sporthub.config.PortableDevelopmentGuard.connection(
                                            any(), eq(ds), eq(false)))
                    .thenAnswer(i -> null);
            runner.run();
            assertEquals(42, f.ranks.size());
            assertEquals(0, f.encoder.count);
            assertEquals(23, f.users.size());
            var saved = new HashMap<>(f.ranks);
            runner.run();
            assertEquals(saved, f.ranks);
            assertEquals(23, f.users.size());
            assertEquals(0, f.encoder.count);
            portable.verify(
                    () ->
                            com.sporthub.config.PortableDevelopmentGuard.verifyV11DemoAccounts(
                                    f.env, ds),
                    times(2));
            verify(f.rankInitialization, times(2)).prepare();
            verify(f.rankScope, times(42)).initialize(any());
            verify(f.em, never()).persist(any());
        }
    }

    static class Fixture {
        final EntityManager em = mock(EntityManager.class);
        final PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        final MockEnvironment env = new MockEnvironment();
        final Encoding encoder = new Encoding();
        final List<User> users = new ArrayList<>();
        final List<UserRole> links = new ArrayList<>();
        String liveSchema = "sporthub_dev_unit_only";
        boolean committed, failAudit;
        final AccountRankInitialization rankInitialization = mock(AccountRankInitialization.class);
        final AccountRankInitialization.Prepared rankScope =
                mock(AccountRankInitialization.Prepared.class);
        final java.util.Map<String, com.sporthub.domain.ranking.RankCreationPolicy.Rank> ranks =
                new java.util.HashMap<>();
        final DevelopmentDemoAccountSeeder seed =
                new DevelopmentDemoAccountSeeder(
                        em, tx, encoder, VALIDATOR, env, rankInitialization);

        String key(String suffix) {
            return DevelopmentDemoAccountSeeder.PREFIX + suffix;
        }

        @SuppressWarnings("unchecked")
        Fixture() {
            when(rankInitialization.prepare()).thenReturn(rankScope);
            doAnswer(
                            call -> {
                                User user = call.getArgument(0);
                                com.sporthub.domain.ranking.RankCreationCore.initializeAccount(
                                        user.getId(),
                                        new com.sporthub.domain.ranking
                                                .RankInitializationParticipant() {
                                            public void requireAccountTransaction() {}

                                            public List<Long> lockedActiveSportIds() {
                                                return List.of(1L, 3L);
                                            }

                                            public Optional<
                                                            com.sporthub.domain.ranking
                                                                    .RankCreationPolicy.Rank>
                                                    findRank(long u, long sport) {
                                                return Optional.ofNullable(
                                                        ranks.get(u + ":" + sport));
                                            }

                                            public com.sporthub.domain.ranking.RankCreationPolicy
                                                            .Rank
                                                    insertInitialRank(
                                                            com.sporthub.domain.ranking
                                                                            .RankCreationPolicy.Rank
                                                                    r) {
                                                var saved =
                                                        new com.sporthub.domain.ranking
                                                                .RankCreationPolicy.Rank(
                                                                ranks.size() + 1,
                                                                r.userId(),
                                                                r.sportId(),
                                                                r.ratingPoints(),
                                                                r.rankTier(),
                                                                r.rankedMatches(),
                                                                r.wins(),
                                                                r.losses(),
                                                                r.draws());
                                                ranks.put(r.userId() + ":" + r.sportId(), saved);
                                                return saved;
                                            }
                                        });
                                return null;
                            })
                    .when(rankScope)
                    .initialize(any(User.class));
            when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus(true));
            doAnswer(
                            c -> {
                                committed = true;
                                return null;
                            })
                    .when(tx)
                    .commit(any());
            var session = mock(Session.class);
            when(em.unwrap(Session.class)).thenReturn(session);
            var identity = mock(Query.class);
            when(em.createNativeQuery("SELECT DATABASE(),@@server_uuid")).thenReturn(identity);
            when(identity.getResultList())
                    .thenAnswer(
                            c ->
                                    Collections.singletonList(
                                            new Object[] {
                                                liveSchema, "00000000-0000-0000-0000-000000000001"
                                            }));
            var roleQuery = mock(TypedQuery.class, RETURNS_SELF);
            when(em.createQuery(startsWith("select r from Role"), eq(Role.class)))
                    .thenReturn(roleQuery);
            when(roleQuery.getResultList()).thenReturn(roles());
            var userQuery = mock(TypedQuery.class, RETURNS_SELF);
            when(em.createQuery(startsWith("select u from User"), eq(User.class)))
                    .thenReturn(userQuery);
            when(userQuery.getResultList()).thenAnswer(c -> List.copyOf(users));
            doAnswer(
                            c -> {
                                Object row = c.getArgument(0);
                                if (row instanceof User u) {
                                    u.setId((long) users.size() + 1);
                                    users.add(u);
                                } else if (row instanceof UserRole link) {
                                    if (failAudit)
                                        throw new IllegalStateException(
                                                "Injected role insertion failure");
                                    links.add(link);
                                } else fail("No unrelated entities");
                                return null;
                            })
                    .when(em)
                    .persist(any());
        }

        void approve() {
            env.setActiveProfiles("dev");
            env.withProperty(
                            "spring.datasource.url",
                            "jdbc:mysql://localhost:3306/sporthub_dev_unit_only")
                    .withProperty("spring.datasource.username", "root")
                    .withProperty("spring.datasource.password", "synthetic-only")
                    .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                    .withProperty("spring.flyway.enabled", "true");
            env.withProperty(key("enabled"), "true")
                    .withProperty(key("dry-run"), "false")
                    .withProperty(key("consent"), DevelopmentDemoAccountSeeder.CONSENT)
                    .withProperty(key("approved-schema"), "sporthub_dev_unit_only")
                    .withProperty(
                            key("approved-server-uuid"), "00000000-0000-0000-0000-000000000001")
                    .withProperty(key("shared-password"), configuredInput());
        }
    }

    @Test
    void normalDevStartupCreatesOriginal23ThenPreservesEverythingOnSecondStartup()
            throws Exception {
        var f = new Fixture();
        String schema = "sporthub_dev_unit";
        f.liveSchema = schema;
        f.env.setActiveProfiles("dev");
        f.env.withProperty("spring.datasource.url", "jdbc:mysql://localhost:3306/" + schema)
                .withProperty("spring.datasource.username", "root")
                .withProperty("spring.datasource.password", "synthetic-only")
                .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("spring.flyway.enabled", "true")
                .withProperty("app.demo-accounts.enabled", "true")
                .withProperty(f.key("shared-password"), configuredInput());
        var ds = portableDataSource(schema);
        var runner =
                new com.sporthub.seeder.LocalDemoAccountStartup(
                        f.env, ds, f.tx, f.encoder, VALIDATOR, f.rankInitialization);
        org.springframework.test.util.ReflectionTestUtils.setField(runner, "em", f.em);
        runner.run();
        assertEquals(23, f.users.size());
        assertEquals(23, f.links.size());
        assertEquals(23, f.encoder.count);
        assertTrue(f.committed);
        assertEquals(
                20, f.links.stream().filter(l -> "USER".equals(l.getRole().getName())).count());
        var hashes = f.users.stream().map(User::getPasswordHash).toList();
        var profiles = f.users.stream().map(User::getProfile).toList();
        var ids = f.users.stream().map(User::getId).toList();
        runner.run();
        assertEquals(23, f.users.size());
        assertEquals(23, f.links.size());
        assertEquals(23, f.encoder.count);
        assertEquals(hashes, f.users.stream().map(User::getPasswordHash).toList());
        assertEquals(profiles, f.users.stream().map(User::getProfile).toList());
        assertEquals(ids, f.users.stream().map(User::getId).toList());
        verify(f.tx, times(2)).commit(any());
        f.users.getFirst().getProfile().setFullName("Changed by developer");
        assertThrows(IllegalStateException.class, () -> runner.run());
        assertEquals(23, f.users.size());
        assertEquals(hashes, f.users.stream().map(User::getPasswordHash).toList());
        assertEquals(23, f.encoder.count);
    }

    @Test
    void automaticStartupRejectsOwnerOrMixedTargetsBeforeJdbcAndSkipsOtherProfiles() {
        var ds = mock(javax.sql.DataSource.class);
        var tx = mock(PlatformTransactionManager.class);
        var encoder = mock(PasswordEncoder.class);
        var env =
                new MockEnvironment()
                        .withProperty("app.demo-accounts.enabled", "true")
                        .withProperty(
                                "spring.datasource.url",
                                "jdbc:mysql://localhost:3306/sporthub_demo_acceptance_2026")
                        .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                        .withProperty("spring.flyway.enabled", "true");
        env.setActiveProfiles("dev");
        var runner =
                new com.sporthub.seeder.LocalDemoAccountStartup(
                        env, ds, tx, encoder, VALIDATOR, mock(AccountRankInitialization.class));
        assertThrows(IllegalStateException.class, () -> runner.run());
        env.setActiveProfiles("dev", "qa");
        assertThrows(IllegalStateException.class, () -> runner.run());
        for (String profile : List.of("production", "local-e2e", "qa")) {
            env.setActiveProfiles(profile);
            assertDoesNotThrow(() -> runner.run());
        }
        verifyNoInteractions(ds, tx, encoder);
    }

    @Test
    void autoV11CreatesOnlyAccountsAndPreservesRanksAndUsersOnRepeat() {
        var f = new Fixture();
        f.approve();
        f.env.withProperty("DB_AUTO_MIGRATE_V11", "true")
                .withProperty("app.demo-accounts.enabled", "true")
                .withProperty(f.key("enabled"), "false");
        var ds = mock(javax.sql.DataSource.class);
        var target =
                new com.sporthub.config.PortableDevelopmentGuard.Target(
                        "jdbc:mysql://localhost:3306/" + f.liveSchema, f.liveSchema, 3306);
        var runner =
                new com.sporthub.seeder.LocalDemoAccountStartup(
                        f.env, ds, f.tx, f.encoder, VALIDATOR, f.rankInitialization);
        org.springframework.test.util.ReflectionTestUtils.setField(runner, "em", f.em);
        var nonzero =
                new com.sporthub.domain.ranking.RankCreationPolicy.Rank(
                        99, 1, 1, -351, "IRON", 9, 2, 6, 1);
        f.ranks.put("1:1", nonzero);
        try (var portable =
                        mockStatic(
                                com.sporthub.config.PortableDevelopmentGuard.class,
                                i ->
                                        Set.of("configured", "connection", "verifyV11DemoAccounts")
                                                        .contains(i.getMethod().getName())
                                                ? null
                                                : i.callRealMethod());
                var queries =
                        mockConstruction(
                                JdbcTemplate.class,
                                (q, c) ->
                                        when(q.queryForObject("SELECT @@server_uuid", String.class))
                                                .thenReturn(
                                                        "00000000-0000-0000-0000-000000000001"))) {
            portable.when(() -> com.sporthub.config.PortableDevelopmentGuard.configured(any()))
                    .thenReturn(target);
            portable.when(
                            () ->
                                    com.sporthub.config.PortableDevelopmentGuard.connection(
                                            any(), eq(ds), eq(false)))
                    .thenAnswer(i -> null);
            portable.when(
                            () ->
                                    com.sporthub.config.PortableDevelopmentGuard
                                            .verifyV11DemoAccounts(f.env, ds))
                    .thenAnswer(
                            i -> {
                                assertTrue(f.users.isEmpty() || f.users.size() == 23);
                                return null;
                            });
            portable.clearInvocations();
            runner.run();
            assertEquals(23, f.users.size());
            assertEquals(23, f.links.size());
            assertEquals(23, f.encoder.count);
            var hashes = f.users.stream().map(User::getPasswordHash).toList();
            var profiles = f.users.stream().map(User::getProfile).toList();
            var links = List.copyOf(f.links);
            runner.run();
            assertEquals(23, f.users.size());
            assertEquals(23, f.links.size());
            assertEquals(23, f.encoder.count);
            assertEquals(hashes, f.users.stream().map(User::getPasswordHash).toList());
            assertEquals(profiles, f.users.stream().map(User::getProfile).toList());
            assertEquals(links, f.links);
            assertEquals(Map.of("1:1", nonzero), f.ranks);
            verifyNoInteractions(f.rankInitialization, f.rankScope);
            portable.verify(
                    () ->
                            com.sporthub.config.PortableDevelopmentGuard.verifyV11DemoAccounts(
                                    f.env, ds),
                    times(2));
            var order = inOrder(f.em);
            order.verify(f.em).createNativeQuery("SELECT DATABASE(),@@server_uuid");
            order.verify(f.em).createQuery(startsWith("select r from Role"), eq(Role.class));
            verify(f.tx, times(2)).commit(any());
            verifyNoInteractions(ds);
        }
    }

    @Test
    void autoV11SchemaFailureRollsBackBeforeAccountsRolesOrEncoding() {
        var f = new Fixture();
        f.approve();
        f.env.withProperty("DB_AUTO_MIGRATE_V11", "true")
                .withProperty("app.demo-accounts.enabled", "true")
                .withProperty(f.key("enabled"), "false");
        var ds = mock(javax.sql.DataSource.class);
        var target =
                new com.sporthub.config.PortableDevelopmentGuard.Target(
                        "jdbc:mysql://localhost:3306/" + f.liveSchema, f.liveSchema, 3306);
        var runner =
                new com.sporthub.seeder.LocalDemoAccountStartup(
                        f.env, ds, f.tx, f.encoder, VALIDATOR, f.rankInitialization);
        org.springframework.test.util.ReflectionTestUtils.setField(runner, "em", f.em);
        try (var portable =
                        mockStatic(
                                com.sporthub.config.PortableDevelopmentGuard.class,
                                i ->
                                        Set.of("configured", "connection", "verifyV11DemoAccounts")
                                                        .contains(i.getMethod().getName())
                                                ? null
                                                : i.callRealMethod());
                var queries =
                        mockConstruction(
                                JdbcTemplate.class,
                                (q, c) ->
                                        when(q.queryForObject("SELECT @@server_uuid", String.class))
                                                .thenReturn(
                                                        "00000000-0000-0000-0000-000000000001"))) {
            portable.when(() -> com.sporthub.config.PortableDevelopmentGuard.configured(any()))
                    .thenReturn(target);
            portable.when(
                            () ->
                                    com.sporthub.config.PortableDevelopmentGuard.connection(
                                            any(), eq(ds), eq(false)))
                    .thenAnswer(i -> null);
            portable.when(
                            () ->
                                    com.sporthub.config.PortableDevelopmentGuard
                                            .verifyV11DemoAccounts(f.env, ds))
                    .thenThrow(new IllegalStateException("missing V11 evidence"));
            assertThrows(IllegalStateException.class, runner::run);
            assertTrue(f.users.isEmpty());
            assertTrue(f.links.isEmpty());
            assertEquals(0, f.encoder.count);
            verify(f.em, never()).createQuery(anyString(), eq(Role.class));
            verify(f.em, never()).createQuery(anyString(), eq(User.class));
            verify(f.em, never()).persist(any());
            verifyNoInteractions(f.rankInitialization, f.rankScope, ds);
            verify(f.tx).rollback(any());
            verify(f.tx, never()).commit(any());
        }
    }

    @Test
    void autoV11DemoOffDoesNotReadIdentityPasswordOrStartTransaction() {
        var f = new Fixture();
        f.env.withProperty("DB_AUTO_MIGRATE_V11", "true")
                .withProperty("app.demo-accounts.enabled", "false");
        var ds = mock(javax.sql.DataSource.class);
        var runner =
                new com.sporthub.seeder.LocalDemoAccountStartup(
                        f.env, ds, f.tx, f.encoder, VALIDATOR, f.rankInitialization);
        org.springframework.test.util.ReflectionTestUtils.setField(runner, "em", f.em);
        runner.run();
        verifyNoInteractions(ds, f.em, f.tx, f.rankInitialization, f.rankScope);
        assertEquals(0, f.encoder.count);
    }

    static javax.sql.DataSource portableDataSource(String schema) throws Exception {
        var ds = mock(javax.sql.DataSource.class);
        var c = mock(java.sql.Connection.class);
        var meta = mock(java.sql.DatabaseMetaData.class);
        var st = mock(java.sql.Statement.class);
        when(ds.getConnection()).thenReturn(c);
        when(c.getMetaData()).thenReturn(meta);
        when(meta.getURL()).thenReturn("jdbc:mysql://localhost:3306/" + schema);
        when(c.getCatalog()).thenReturn(schema);
        when(c.createStatement()).thenReturn(st);
        var identity = mock(java.sql.ResultSet.class);
        when(st.executeQuery(startsWith("SELECT VERSION()"))).thenReturn(identity);
        when(identity.next()).thenReturn(true);
        when(identity.getString(1)).thenReturn("8.0.46");
        when(identity.getInt(2)).thenReturn(3306);
        when(identity.getString(3)).thenReturn(schema);
        when(identity.getString(4)).thenReturn("root@localhost");
        when(identity.getString(5)).thenReturn("NONE");
        when(identity.getString(6)).thenReturn("");
        when(identity.getInt(7)).thenReturn(0);
        when(identity.getInt(8)).thenReturn(1);
        when(identity.getInt(9)).thenReturn(1);
        when(identity.getString(10)).thenReturn("STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION");
        var prepared = mock(java.sql.PreparedStatement.class);
        var charset = mock(java.sql.ResultSet.class);
        when(c.prepareStatement(startsWith("SELECT DEFAULT_CHARACTER_SET_NAME")))
                .thenReturn(prepared);
        when(prepared.executeQuery()).thenReturn(charset);
        when(charset.next()).thenReturn(true);
        when(charset.getString(1)).thenReturn("utf8mb4");
        when(charset.getString(2)).thenReturn("utf8mb4_0900_ai_ci");
        when(st.executeQuery("SELECT @@server_uuid"))
                .thenAnswer(
                        call -> {
                            var row = mock(java.sql.ResultSet.class);
                            var columns = mock(java.sql.ResultSetMetaData.class);
                            when(row.getMetaData()).thenReturn(columns);
                            when(columns.getColumnCount()).thenReturn(1);
                            when(row.next()).thenReturn(true, false);
                            when(row.getString(1))
                                    .thenReturn("00000000-0000-0000-0000-000000000001");
                            return row;
                        });
        return ds;
    }
}
