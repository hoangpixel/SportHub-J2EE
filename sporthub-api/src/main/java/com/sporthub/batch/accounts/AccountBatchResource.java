package com.sporthub.batch.accounts;

import com.sporthub.batch.shared.BatchResource;
import com.sporthub.dto.request.CreateAdminUserRequest;
import com.sporthub.repository.UserRepository;
import com.sporthub.service.UserService;
import com.sporthub.enums.UserStatus;
import jakarta.validation.Validator;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public final class AccountBatchResource implements BatchResource {
    private final UserService service;
    private final UserRepository users;
    private final Validator validator;

    public AccountBatchResource(UserService service, UserRepository users, Validator validator) {
        this.service = service;
        this.users = users;
        this.validator = validator;
    }

    public String id() {
        return "ACCOUNT";
    }

    public List<String> importColumns() {
        return List.of("username", "email", "fullName", "password");
    }

    public Set<String> exportColumns() {
        return Set.of("username", "email", "fullName", "roles", "status");
    }

    public String importPermission() {
        return "CREATE_USER";
    }

    public String exportPermission() {
        return "VIEW_USERS";
    }

    public List<String> validateForActor(Actor actor, List<String> row) {
        return validate(row);
    }

    public void writeForActor(Actor actor, List<String> row) {
        write(row);
    }

    public List<Map<String, Object>> exportForActor(
            Actor actor, Map<String, String> filters, int page, int size) {
        return exportPage(filters, page, size);
    }

    public Set<String> secretColumns() {
        return Set.of("password");
    }

    public List<String> instructions() {
        return List.of(
                "Chỉ tạo tài khoản USER; không ghi đè tài khoản đã có.",
                "Profile, Role và Rank còn thiếu được tạo cùng transaction theo quy tắc Sport/Season hiện tại: Elo 0, IRON, bộ đếm 0; các môn bị chặn sẽ được trì hoãn.",
                "CSV chứa mật khẩu riêng từng tài khoản. Không chia sẻ file; preview và báo cáo không hiển thị mật khẩu. Không tự gửi email.");
    }

    public Map<String, String> catchUpAction() {
        return Map.of(
                "path",
                "/admin/batch/ACCOUNT/rank-catch-up",
                "permission",
                "MANAGE_RANK_SEASONS",
                "label",
                "Bổ sung Rank còn thiếu",
                "targetKey",
                "userId",
                "targetLabel",
                "ID tài khoản bổ sung Rank",
                "description",
                "Thao tác Rank riêng, cần quyền quản lý mùa. Không reset Elo hiện có.",
                "successMessage",
                "Máy chủ đã xử lý bổ sung Rank theo quy tắc mùa hiện tại.");
    }

    public List<String> duplicateKeys(List<String> row) {
        return row.size() == 4
                ? List.of(
                        "USERNAME:" + row.get(0).strip().toLowerCase(Locale.ROOT),
                        "EMAIL:" + row.get(1).strip().toLowerCase(Locale.ROOT))
                : List.of();
    }

    private CreateAdminUserRequest request(List<String> row) {
        if (row.size() != 4) throw new IllegalArgumentException("COLUMN_COUNT");
        var request = new CreateAdminUserRequest();
        request.setUsername(row.get(0).strip());
        request.setEmail(row.get(1).strip());
        request.setFullName(row.get(2).strip());
        request.setPassword(row.get(3));
        request.setRoles(Set.of("USER"));
        request.setStatus(UserStatus.ACTIVE);
        return request;
    }

    public List<String> validate(List<String> row) {
        if (row.size() != 4) return List.of("COLUMN_COUNT");
        var request = request(row);
        var errors = new TreeSet<String>();
        for (var violation : validator.validate(request))
            errors.add(
                    "INVALID_" + violation.getPropertyPath().toString().toUpperCase(Locale.ROOT));
        if (request.getPassword().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
            errors.add("INVALID_PASSWORD");
        if (users.existsByUsername(request.getUsername())) errors.add("USERNAME_EXISTS");
        if (users.existsByEmail(request.getEmail())) errors.add("EMAIL_EXISTS");
        return List.copyOf(errors);
    }

    public void write(List<String> row) {
        if (!validate(row).isEmpty()) throw new IllegalArgumentException("ACCOUNT_CONFLICT");
        service.createUser(request(row));
    }

    public void validateFilters(Map<String, String> filters) {
        if (!Set.of("keyword", "status", "role", "sortBy", "direction")
                        .containsAll(filters.keySet())
                || filters.values().stream().anyMatch(v -> v == null || v.length() > 150))
            throw new IllegalArgumentException("INVALID_EXPORT_FILTERS");
        if (filters.containsKey("status")) UserStatus.valueOf(filters.get("status"));
        if (!Set.of("id", "username", "email", "status")
                        .contains(filters.getOrDefault("sortBy", "id"))
                || !Set.of("asc", "desc").contains(filters.getOrDefault("direction", "desc")))
            throw new IllegalArgumentException("INVALID_EXPORT_ORDER");
    }

    public List<Map<String, Object>> exportPage(Map<String, String> filters, int page, int size) {
        validateFilters(filters);
        return service
                .getUsers(
                        filters.getOrDefault("keyword", ""),
                        page,
                        size,
                        filters.containsKey("status")
                                ? UserStatus.valueOf(filters.get("status"))
                                : null,
                        filters.get("role"),
                        filters.getOrDefault("sortBy", "id"),
                        filters.getOrDefault("direction", "desc"))
                .getContent()
                .stream()
                .map(
                        u -> {
                            Map<String, Object> fields = new HashMap<>();
                            fields.put("username", u.getUsername());
                            fields.put("email", u.getEmail());
                            fields.put("fullName", u.getFullName());
                            fields.put("roles", String.join("|", u.getRoles()));
                            fields.put("status", u.getStatus());
                            return fields;
                        })
                .toList();
    }
}
