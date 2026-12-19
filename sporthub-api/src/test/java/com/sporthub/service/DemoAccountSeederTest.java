package com.sporthub.service;

import com.sporthub.config.FreshE2eGuard;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.repository.*;
import com.sporthub.seeder.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.*;
import org.springframework.core.env.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(
        properties = {
            "app.demo-accounts.enabled=true",
            "spring.jpa.hibernate.ddl-auto=create-drop",
            "spring.jpa.show-sql=false",
            "logging.level.org.hibernate.SQL=OFF"
        },
        showSql = false)
@Import({RoleSeeder.class, DemoAccountSeederTest.Encoding.class})
class DemoAccountSeederTest {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class Encoding {
        @Bean
        PasswordEncoder encoder() {
            return new BCryptPasswordEncoder(4);
        }
    }

    @MockBean FreshE2eGuard guard;
    DemoAccountSeeder seed;
    @Autowired RoleSeeder roleSeed;
    @Autowired UserRepository users;
    @Autowired UserRoleRepository links;
    @Autowired RoleRepository roles;
    @Autowired UserAuthProviderRepository providers;
    @Autowired ConfigurableEnvironment env;
    @Autowired PasswordEncoder encoder;
    final Map<String, Object> values = new HashMap<>();

    @BeforeEach
    void setup() {

        values.put("DEMO_DEFAULT_PASSWORD", UUID.randomUUID().toString() + "Aa!");
        for (String r : List.of("ADMIN", "OWNER", "STAFF", "USER")) {
            values.put("DEMO_" + r + "_EMAIL", r.toLowerCase(Locale.ROOT) + "@example.invalid");
            values.put("DEMO_" + r + "_PASSWORD", UUID.randomUUID().toString() + "Aa!");
        }
        env.getPropertySources()
                .addFirst(new MapPropertySource("synthetic-demo-credentials", values));
        roleSeed.seed();
        seed = new DemoAccountSeeder(guard, users, roles, links, encoder, env);
    }

    @AfterEach
    void cleanup() {
        env.getPropertySources().remove("synthetic-demo-credentials");
    }

    @Test
    void freshBatchCreatesFourActiveLocalAccountsWithExactRoles() {
        seed.run();
        assertEquals(4, users.count());
        assertEquals(4, links.count());
        assertEquals(0, providers.count());
        for (String r : List.of("ADMIN", "OWNER", "STAFF", "USER")) {
            var u = users.findByUsername(r.toLowerCase(Locale.ROOT) + "01").orElseThrow();
            assertEquals(UserStatus.ACTIVE, u.getStatus());
            assertNotNull(u.getProfile());
            assertEquals(r, links.findByUser_Id(u.getId()).get(0).getRole().getName());
            assertTrue(
                    encoder.matches(
                            (String) values.get("DEMO_" + r + "_PASSWORD"), u.getPasswordHash()));
        }
    }

    @Test
    void rerunNeverCreatesDuplicatesOrReencodesPasswords() {
        seed.run();
        var before = users.findByUsername("admin01").orElseThrow().getPasswordHash();
        seed.run();
        assertEquals(4, users.count());
        assertEquals(4, links.count());
        assertEquals(before, users.findByUsername("admin01").orElseThrow().getPasswordHash());
    }

    @Test
    void existingUserChangesArePreservedEvenWhenConfiguredPasswordChanges() {
        seed.run();
        var u = users.findByUsername("user01").orElseThrow();
        String changed = encoder.encode(UUID.randomUUID().toString());
        u.setPasswordHash(changed);
        u.setCredentialVersion(9);
        u.getProfile().setFullName("Owner edited profile");
        users.flush();
        values.put("DEMO_USER_PASSWORD", UUID.randomUUID().toString());
        seed.run();
        assertEquals(changed, u.getPasswordHash());
        assertEquals(9, u.getCredentialVersion());
        assertEquals("Owner edited profile", u.getProfile().getFullName());
        assertEquals(4, users.count());
    }

    @Test
    void privateDefaultSecretCreatesAccountsWithoutPerAccountPasswordOverrides() {
        values.clear();
        String privateSecret = UUID.randomUUID().toString() + "Aa!";
        values.put("DEMO_DEFAULT_PASSWORD", privateSecret);

        for (String role : List.of("ADMIN", "OWNER", "STAFF", "USER"))
            values.put(
                    "DEMO_" + role + "_EMAIL", role.toLowerCase(Locale.ROOT) + "@example.invalid");
        var expected =
                Map.of(
                        "admin01",
                        "admin@example.invalid",
                        "owner01",
                        "owner@example.invalid",
                        "staff01",
                        "staff@example.invalid",
                        "user01",
                        "user@example.invalid");
        seed.run();
        expected.forEach(
                (name, email) -> {
                    var u = users.findByUsername(name).orElseThrow();
                    assertEquals(email, u.getEmail());
                    assertTrue(encoder.matches(privateSecret, u.getPasswordHash()));
                });
        seed.run();
        assertEquals(4, users.count());
        assertEquals(4, links.count());
    }

    @Test
    void missingDefaultSecretFailsBeforeAnyAccountWrite() {
        values.remove("DEMO_DEFAULT_PASSWORD");
        var error = assertThrows(IllegalStateException.class, seed::run);
        assertEquals(0, users.count());
        assertFalse(error.getMessage().contains("@"));
    }

    @Test
    void weakDefaultSecretFailsEvenWithStrongPerAccountOverrides() {
        for (String weak : List.of("", " ", "a".repeat(20), "A1!".repeat(8))) {
            values.put("DEMO_DEFAULT_PASSWORD", weak);
            var error = assertThrows(IllegalStateException.class, seed::run);
            assertEquals(0, users.count());
            if (!weak.isEmpty() && !weak.isBlank()) assertFalse(error.getMessage().contains(weak));
        }
    }

    @Test
    void sharedDemoPasswordsAreAllowed() {
        values.put("DEMO_OWNER_PASSWORD", values.get("DEMO_ADMIN_PASSWORD"));
        seed.run();
        assertEquals(4, users.count());
    }

    @Test
    void blankShortOversizedOrControlCharacterPasswordsCreateNothing() {
        for (String invalid :
                List.of("", " ", "x".repeat(15), "x".repeat(73), "x".repeat(14) + "\n")) {
            values.put("DEMO_USER_PASSWORD", invalid);
            assertThrows(IllegalStateException.class, seed::run);
            assertEquals(0, users.count());
        }
    }

    @Test
    void duplicateOrInvalidEmailsCreateNothing() {
        values.put("DEMO_USER_EMAIL", values.get("DEMO_ADMIN_EMAIL"));
        assertThrows(IllegalStateException.class, seed::run);
        assertEquals(0, users.count());
        values.put("DEMO_USER_EMAIL", "Name <one@example.invalid>");
        assertThrows(IllegalStateException.class, seed::run);
        assertEquals(0, users.count());
    }

    @Test
    void occupiedEmailDoesNotModifyOrCreateAccounts() {
        var u = new User();
        u.setUsername("registered-user");
        u.setEmail((String) values.get("DEMO_USER_EMAIL"));
        String hash = encoder.encode(UUID.randomUUID().toString());
        u.setPasswordHash(hash);
        users.saveAndFlush(u);
        assertThrows(IllegalStateException.class, seed::run);
        assertEquals(1, users.count());
        assertEquals(hash, u.getPasswordHash());
    }

    @Test
    void occupiedUsernameWithWrongEmailFailsWithoutOverwrite() {
        seed.run();
        var u = users.findByUsername("admin01").orElseThrow();
        u.setEmail("changed@example.invalid");
        users.flush();
        assertThrows(IllegalStateException.class, seed::run);
        assertEquals("changed@example.invalid", u.getEmail());
        assertEquals(4, users.count());
    }

    @Test
    void wrongOrExtraRoleIsNotPromotedOrRemoved() {
        seed.run();
        var u = users.findByUsername("user01").orElseThrow();
        var role = roles.findByName("ADMIN").orElseThrow();
        var link = new UserRole();
        link.setId(new UserRoleId(u.getId(), role.getId()));
        link.setUser(u);
        link.setRole(role);
        links.saveAndFlush(link);
        assertThrows(IllegalStateException.class, seed::run);
        assertEquals(2, links.findByUser_Id(u.getId()).size());
    }

    @Test
    void googleOnlyOrInactiveAccountsAreNotConverted() {
        seed.run();
        var u = users.findByUsername("owner01").orElseThrow();
        u.setPasswordHash(null);
        users.flush();
        assertThrows(IllegalStateException.class, seed::run);
        assertNull(u.getPasswordHash());
        u.setPasswordHash(encoder.encode(UUID.randomUUID().toString()));
        u.setStatus(UserStatus.INACTIVE);
        users.flush();
        assertThrows(IllegalStateException.class, seed::run);
        assertEquals(UserStatus.INACTIVE, u.getStatus());
    }
}
