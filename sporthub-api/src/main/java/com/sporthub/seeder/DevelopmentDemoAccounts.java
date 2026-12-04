package com.sporthub.seeder;

import com.sporthub.dto.request.RegisterRequest;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.security.crypto.password.PasswordEncoder;

public final class DevelopmentDemoAccounts {
    private DevelopmentDemoAccounts() {}

    public record Specification(String username, String email, String fullName, String role) {}

    public record NewAccount(User user, Role role) {
        @Override
        public String toString() {
            return "NewAccount[REDACTED]";
        }
    }

    private static final List<Specification> SPECIFICATIONS = specifications();

    private static List<Specification> specifications() {
        var names =
                List.of(
                        "Nguyễn Minh Anh",
                        "Trần Quốc Bảo",
                        "Lê Hoàng Dũng",
                        "Phạm Ngọc Hà",
                        "Hoàng Gia Huy",
                        "Vũ Thu Hương",
                        "Đặng Tuấn Kiệt",
                        "Bùi Khánh Linh",
                        "Đỗ Hải Long",
                        "Hồ Quang Minh",
                        "Ngô Bảo Ngọc",
                        "Dương Thanh Phong",
                        "Lý Phương Thảo",
                        "Đinh Anh Thư",
                        "Mai Đức Toàn",
                        "Trịnh Bích Trâm",
                        "Phan Minh Tú",
                        "Cao Thanh Vân",
                        "Võ Nhật Vy",
                        "Tạ Hải Yến");
        var result = new ArrayList<Specification>();
        for (int i = 0; i < names.size(); i++) {
            String name = String.format(Locale.ROOT, "user%02d", i + 1);
            result.add(new Specification(name, name + "@example.com", names.get(i), "USER"));
        }
        result.addAll(
                List.of(
                        new Specification(
                                "admin01", "admin01@example.com", "Quản trị demo", "ADMIN"),
                        new Specification(
                                "owner01", "owner01@example.com", "Chủ sân demo", "OWNER"),
                        new Specification(
                                "staff01", "staff01@example.com", "Nhân viên demo", "STAFF")));
        return List.copyOf(result);
    }

    public static List<Specification> accounts() {
        return SPECIFICATIONS;
    }

    public static boolean initializesRank(User user) {
        if (user == null || user.getStatus() != UserStatus.ACTIVE) return false;
        return SPECIFICATIONS.stream()
                .anyMatch(
                        s ->
                                Set.of("USER", "OWNER").contains(s.role())
                                        && s.username().equals(user.getUsername())
                                        && s.email().equalsIgnoreCase(user.getEmail())
                                        && user.getUserRoles() != null
                                        && user.getUserRoles().size() == 1
                                        && user.getUserRoles().getFirst().getRole() != null
                                        && s.role()
                                                .equals(
                                                        user.getUserRoles()
                                                                .getFirst()
                                                                .getRole()
                                                                .getName()));
    }

    public static List<NewAccount> buildMissing(
            List<User> existing,
            List<Role> roles,
            String sharedPassword,
            PasswordEncoder encoder,
            Validator validator) {
        Objects.requireNonNull(existing);
        Objects.requireNonNull(roles);
        Objects.requireNonNull(encoder);
        Objects.requireNonNull(validator);

        if (sharedPassword == null
                || !validator
                        .validateValue(RegisterRequest.class, "password", sharedPassword)
                        .isEmpty()
                || sharedPassword.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new IllegalStateException("DEVELOPMENT_DEMO_PASSWORD_POLICY_REJECTED");
        var canonical = new HashMap<String, Role>();
        for (String name : List.of("USER", "ADMIN", "OWNER", "STAFF")) {
            var matches = roles.stream().filter(r -> name.equalsIgnoreCase(r.getName())).toList();
            if (matches.size() != 1
                    || !name.equals(matches.getFirst().getName())
                    || matches.getFirst().getId() == null
                    || matches.getFirst().getId() <= 0)
                throw new IllegalStateException(
                        "DEVELOPMENT_DEMO_CANONICAL_ROLE_REQUIRED: " + name);
            canonical.put(name, matches.getFirst());
        }
        var missing = new ArrayList<Specification>();
        for (var spec : SPECIFICATIONS) {
            var users =
                    existing.stream()
                            .filter(u -> spec.username().equalsIgnoreCase(u.getUsername()))
                            .toList();
            var emails =
                    existing.stream()
                            .filter(u -> spec.email().equalsIgnoreCase(u.getEmail()))
                            .toList();
            if (users.isEmpty() && emails.isEmpty()) {
                missing.add(spec);
                continue;
            }
            if (users.size() != 1 || emails.size() != 1 || users.getFirst() != emails.getFirst())
                throw conflict(spec);
            var u = users.getFirst();
            var links = u.getUserRoles();
            if (u.getId() == null
                    || u.getId() <= 0
                    || u.getStatus() != UserStatus.ACTIVE
                    || u.getPasswordHash() == null
                    || u.getPasswordHash().isBlank()
                    || u.getProfile() == null
                    || !spec.fullName().equals(u.getProfile().getFullName())
                    || links == null
                    || links.size() != 1
                    || links.getFirst().getRole() == null
                    || !Objects.equals(
                            canonical.get(spec.role()).getId(), links.getFirst().getRole().getId())
                    || !spec.role().equals(links.getFirst().getRole().getName()))
                throw conflict(spec);
        }
        var result = new ArrayList<NewAccount>();
        for (var spec : missing) {
            var u = new User();
            u.setUsername(spec.username());
            u.setEmail(spec.email());
            u.setStatus(UserStatus.ACTIVE);
            String hash = encoder.encode(sharedPassword);
            if (hash == null || hash.isBlank() || hash.equals(sharedPassword))
                throw new IllegalStateException("DEVELOPMENT_DEMO_ENCODING_FAILED");
            u.setPasswordHash(hash);
            var profile = new UserProfile();
            profile.setUser(u);
            profile.setFullName(spec.fullName());
            u.setProfile(profile);
            result.add(new NewAccount(u, canonical.get(spec.role())));
        }
        return List.copyOf(result);
    }

    private static IllegalStateException conflict(Specification spec) {
        return new IllegalStateException("DEVELOPMENT_DEMO_IDENTITY_CONFLICT: " + spec.username());
    }
}
