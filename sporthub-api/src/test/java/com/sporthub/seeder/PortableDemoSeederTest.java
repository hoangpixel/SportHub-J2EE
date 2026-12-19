package com.sporthub.seeder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.sporthub.config.FreshE2eGuard;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;

class PortableDemoSeederTest {
    final FreshE2eGuard guard = mock(FreshE2eGuard.class);
    final UserRepository users = mock(UserRepository.class);
    final RoleRepository roles = mock(RoleRepository.class);
    final UserRoleRepository links = mock(UserRoleRepository.class);
    final PasswordEncoder encoder = mock(PasswordEncoder.class);
    final Map<String, User> stored = new HashMap<>();
    final List<UserRole> assigned = new ArrayList<>();
    MockEnvironment env;
    DemoAccountSeeder seeder;

    @BeforeEach
    void setup() {
        env =
                new MockEnvironment()
                        .withProperty("app.demo-accounts.enabled", "true")
                        .withProperty("DEMO_DEFAULT_PASSWORD", UUID.randomUUID() + "Aa!");
        env.setActiveProfiles("dev");
        for (String role : List.of("ADMIN", "OWNER", "STAFF", "USER")) {
            var r = new Role();
            r.setId((long) role.length());
            r.setName(role);
            when(roles.findByName(role)).thenReturn(Optional.of(r));
            env.setProperty(
                    "DEMO_" + role + "_EMAIL", role.toLowerCase(Locale.ROOT) + "@example.invalid");
        }
        when(users.findByUsername(anyString()))
                .thenAnswer(c -> Optional.ofNullable(stored.get(c.getArgument(0))));
        when(users.findByEmailIgnoreCase(anyString()))
                .thenAnswer(
                        c ->
                                stored.values().stream()
                                        .filter(
                                                u ->
                                                        u.getEmail()
                                                                .equalsIgnoreCase(c.getArgument(0)))
                                        .findFirst());
        when(users.saveAndFlush(any()))
                .thenAnswer(
                        c -> {
                            User u = c.getArgument(0);
                            u.setId((long) stored.size() + 1);
                            stored.put(u.getUsername(), u);
                            return u;
                        });
        when(links.saveAndFlush(any()))
                .thenAnswer(
                        c -> {
                            UserRole row = c.getArgument(0);
                            assigned.add(row);
                            return row;
                        });
        when(links.findByUser_Id(anyLong()))
                .thenAnswer(
                        c ->
                                assigned.stream()
                                        .filter(r -> r.getUser().getId().equals(c.getArgument(0)))
                                        .toList());
        when(encoder.encode(anyString())).thenAnswer(c -> "synthetic-hash-" + UUID.randomUUID());
        seeder = new DemoAccountSeeder(guard, users, roles, links, encoder, env);
    }

    @Test
    void optionalDisabledNeverReadsOrEncodesPasswordOrTouchesRepositories() {
        env.setProperty("app.demo-accounts.enabled", "false");
        env.setProperty("DEMO_DEFAULT_PASSWORD", "");
        seeder.run();
        verifyNoInteractions(guard, users, roles, links, encoder);
        assertTrue(stored.isEmpty());
    }

    @Test
    void repeatStartupKeepsAccountHashesAndRolesWithoutAnyNewWrite() {
        seeder.run();
        assertEquals(4, stored.size());
        assertEquals(4, assigned.size());
        var before = new TreeMap<String, String>();
        stored.forEach((k, u) -> before.put(k, u.getPasswordHash()));
        clearInvocations(users, links, encoder);
        env.setProperty("DEMO_DEFAULT_PASSWORD", UUID.randomUUID() + "Ab!");
        seeder.run();
        seeder.run();
        stored.forEach((k, u) -> assertEquals(before.get(k), u.getPasswordHash()));
        assertEquals(4, assigned.size());
        verify(users, never()).saveAndFlush(any());
        verify(links, never()).saveAndFlush(any());
        verifyNoInteractions(encoder);
    }

    @Test
    void changedExistingIdentityFailsWithoutResetOrPermissionRepair() {
        seeder.run();
        assigned.clear();
        String hash = stored.get("user01").getPasswordHash();
        clearInvocations(users, links, encoder);
        assertThrows(IllegalStateException.class, () -> seeder.run());
        assertEquals(hash, stored.get("user01").getPasswordHash());
        verify(users, never()).saveAndFlush(any());
        verify(links, never()).saveAndFlush(any());
        verifyNoInteractions(encoder);
    }

    @Test
    void enablingDemoDoesNotWeakenPasswordPolicyOrCreateAnyPartialAccount() {
        env.setProperty("DEMO_DEFAULT_PASSWORD", "short");
        assertThrows(IllegalStateException.class, () -> seeder.run());
        assertTrue(stored.isEmpty());
        verifyNoInteractions(users, roles, links, encoder);
    }
}
