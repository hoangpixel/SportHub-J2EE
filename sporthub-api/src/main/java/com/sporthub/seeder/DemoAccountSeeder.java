package com.sporthub.seeder;

import com.sporthub.config.FreshE2eGuard;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.repository.*;
import jakarta.mail.internet.InternetAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Profile("dev & !prod & !production")
@ConditionalOnProperty(name = "app.demo-accounts.enabled", havingValue = "true")
@Order(4)
@RequiredArgsConstructor
public class DemoAccountSeeder implements CommandLineRunner {
    private final FreshE2eGuard guard;
    private final UserRepository users;
    private final RoleRepository roles;
    private final UserRoleRepository userRoles;
    private final PasswordEncoder encoder;
    private final Environment env;

    private record Account(String username, String role, String email, String password) {
        @Override
        public String toString() {
            return "DemoAccount[REDACTED]";
        }
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (!env.getProperty("app.demo-accounts.enabled", Boolean.class, false)) return;
        guard.verify(true);
        String defaultPassword = env.getProperty("DEMO_DEFAULT_PASSWORD");
        if (!strongPassword(defaultPassword))
            throw new IllegalStateException(
                    "Demo seed requires a strong private DEMO_DEFAULT_PASSWORD; no accounts created.");
        var accounts = new ArrayList<Account>();
        var addresses = new HashSet<String>();
        for (String role : List.of("ADMIN", "OWNER", "STAFF", "USER")) {
            String defaultEmail =
                    role.equals("ADMIN")
                            ? "sporthubsuporttt@gmail.com"
                            : role.toLowerCase(Locale.ROOT) + "@gmail.com";
            String email = env.getProperty("DEMO_" + role + "_EMAIL", defaultEmail);
            String password = env.getProperty("DEMO_" + role + "_PASSWORD", defaultPassword);
            if (!validEmail(email)
                    || !strongPassword(password)
                    || !addresses.add(email.toLowerCase(Locale.ROOT)))
                throw new IllegalStateException(
                        "Demo credentials missing/invalid/not distinct; no accounts created.");
            accounts.add(new Account(role.toLowerCase(Locale.ROOT) + "01", role, email, password));
        }

        var expectedRoles = new HashMap<String, Role>();
        var missing = new ArrayList<Account>();
        for (Account a : accounts) {
            expectedRoles.put(
                    a.role(),
                    roles.findByName(a.role())
                            .orElseThrow(
                                    () ->
                                            new IllegalStateException(
                                                    "Demo seed requires base roles first.")));
            User existing = users.findByUsername(a.username()).orElse(null);
            User emailOwner = users.findByEmailIgnoreCase(a.email()).orElse(null);
            if (existing == null) {
                if (emailOwner != null) throw conflict();
                missing.add(a);
            } else {
                var links = userRoles.findByUser_Id(existing.getId());
                if (!a.username().equals(existing.getUsername())
                        || !a.email().equalsIgnoreCase(existing.getEmail())
                        || emailOwner == null
                        || !emailOwner.getId().equals(existing.getId())
                        || existing.getStatus() != UserStatus.ACTIVE
                        || existing.getPasswordHash() == null
                        || existing.getPasswordHash().isBlank()
                        || links.size() != 1
                        || !a.role().equals(links.get(0).getRole().getName())) throw conflict();
            }
        }
        for (Account a : missing) {
            var user = new User();
            user.setUsername(a.username());
            user.setEmail(a.email());
            user.setPasswordHash(encoder.encode(a.password()));
            user.setStatus(UserStatus.ACTIVE);
            var profile = new UserProfile();
            profile.setUser(user);
            profile.setFullName(a.username());
            user.setProfile(profile);
            user = users.saveAndFlush(user);
            var role = expectedRoles.get(a.role());
            var link = new UserRole();
            link.setId(new UserRoleId(user.getId(), role.getId()));
            link.setUser(user);
            link.setRole(role);
            userRoles.saveAndFlush(link);
        }
    }

    private static IllegalStateException conflict() {
        return new IllegalStateException(
                "Demo identity collision or role/status mismatch; existing accounts unchanged.");
    }

    private static boolean strongPassword(String value) {
        if (value == null
                || value.isBlank()
                || value.length() < 16
                || value.getBytes(StandardCharsets.UTF_8).length > 72
                || value.chars().anyMatch(Character::isISOControl)
                || value.chars().distinct().count() < 8) return false;
        int classes = 0;
        if (value.chars().anyMatch(Character::isUpperCase)) classes++;
        if (value.chars().anyMatch(Character::isLowerCase)) classes++;
        if (value.chars().anyMatch(Character::isDigit)) classes++;
        if (value.chars().anyMatch(c -> !Character.isLetterOrDigit(c))) classes++;
        return classes >= 3;
    }

    private static boolean validEmail(String value) {
        if (value == null
                || value.length() > 100
                || value.isBlank()
                || !value.equals(value.strip())
                || value.chars().anyMatch(c -> Character.isISOControl(c) || c > 127)) return false;
        try {
            var parsed = new InternetAddress(value, true);
            parsed.validate();
            return !parsed.isGroup()
                    && parsed.getPersonal() == null
                    && value.equals(parsed.getAddress())
                    && value.contains("@");
        } catch (jakarta.mail.internet.AddressException ignored) {
            return false;
        }
    }
}
