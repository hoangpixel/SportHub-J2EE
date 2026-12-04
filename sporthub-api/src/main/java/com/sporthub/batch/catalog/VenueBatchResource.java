package com.sporthub.batch.catalog;

import com.sporthub.batch.shared.BatchResource;
import com.sporthub.constant.Permissions;
import com.sporthub.dto.request.VenueRequest;
import com.sporthub.dto.response.VenueResponse;
import com.sporthub.repository.*;
import com.sporthub.service.VenueService;
import jakarta.validation.Validator;
import java.time.LocalTime;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class VenueBatchResource implements BatchResource {
    private final CatalogBatchScope scope;
    private final VenueService service;
    private final VenueRepository venues;
    private final UserRepository users;
    private final Validator validator;

    public VenueBatchResource(
            CatalogBatchScope scope,
            VenueService service,
            VenueRepository venues,
            UserRepository users,
            Validator validator) {
        this.scope = scope;
        this.service = service;
        this.venues = venues;
        this.users = users;
        this.validator = validator;
    }

    public String id() {
        return "VENUE";
    }

    public String importPermission() {
        return Permissions.CREATE_VENUE;
    }

    public String exportPermission() {
        return Permissions.VIEW_VENUES;
    }

    public List<String> importColumns() {
        return List.of(
                "ownerId",
                "name",
                "address",
                "ward",
                "district",
                "city",
                "phone",
                "openTime",
                "closeTime",
                "description");
    }

    public Set<String> exportColumns() {
        return Set.of(
                "id",
                "ownerId",
                "ownerUsername",
                "name",
                "address",
                "ward",
                "district",
                "city",
                "phone",
                "openTime",
                "closeTime",
                "description",
                "status");
    }

    public List<String> instructions() {
        return List.of(
                "Chỉ tạo cơ sở mới; không ghi đè dữ liệu. Giữ số điện thoại dạng văn bản để không mất số 0 đầu.",
                "ownerId là mã Owner đang hoạt động; chủ sân chỉ nhập cho chính mình. Giờ dùng HH:mm; giờ mở phải trước giờ đóng.",
                "Quyền và điều kiện hợp đồng được kiểm tra lại ở từng dòng. Tên và địa chỉ trùng trong cùng chủ sở hữu sẽ bị từ chối.");
    }

    public List<String> duplicateKeys(List<String> row) {
        if (row.size() != 10) return List.of();
        try {
            return List.of(
                    "VENUE:"
                            + CatalogBatchScope.id(row.get(0))
                            + ":"
                            + CatalogBatchScope.key(row.get(1))
                            + ":"
                            + CatalogBatchScope.key(row.get(2)));
        } catch (RuntimeException invalid) {
            return List.of();
        }
    }

    private VenueRequest request(List<String> row) {
        if (row.size() != 10) throw new IllegalArgumentException("COLUMN_COUNT");
        var r = new VenueRequest();
        r.setOwnerId(CatalogBatchScope.id(row.get(0)));
        r.setName(row.get(1).trim());
        r.setAddress(row.get(2).trim());
        r.setWard(row.get(3).trim());
        r.setDistrict(row.get(4).trim());
        r.setCity(row.get(5).trim());
        r.setPhone(row.get(6).trim());
        if (!row.get(7).matches("[0-9]{2}:[0-9]{2}") || !row.get(8).matches("[0-9]{2}:[0-9]{2}"))
            throw new IllegalArgumentException("INVALID_HOURS");
        r.setOpenTime(LocalTime.parse(row.get(7)));
        r.setCloseTime(LocalTime.parse(row.get(8)));
        r.setDescription(row.get(9));
        return r;
    }

    public List<String> validate(List<String> row) {
        throw new SecurityException("RESOURCE_SCOPE_REQUIRED");
    }

    public void write(List<String> row) {
        throw new SecurityException("RESOURCE_SCOPE_REQUIRED");
    }

    public List<Map<String, Object>> exportPage(Map<String, String> f, int page, int size) {
        throw new SecurityException("RESOURCE_SCOPE_REQUIRED");
    }

    private List<String> check(Actor actor, List<String> row) {
        if (row.size() != 10) return List.of("COLUMN_COUNT");
        VenueRequest r;
        try {
            r = request(row);
        } catch (RuntimeException invalid) {
            return List.of("VENUE_FORMAT_INVALID");
        }
        if (!scope.admin() && r.getOwnerId() != actor.id()) return List.of("VENUE_OUT_OF_SCOPE");
        var errors = new TreeSet<String>();
        if (!validator.validate(r).isEmpty()
                || !r.getOpenTime().isBefore(r.getCloseTime())
                || r.getDescription().length() > 10000) errors.add("VENUE_FORMAT_INVALID");
        var owner = users.findById(r.getOwnerId());
        if (owner.isEmpty()
                || owner.get().getStatus() != com.sporthub.enums.UserStatus.ACTIVE
                || owner.get().getUserRoles().stream()
                        .noneMatch(ur -> "OWNER".equals(ur.getRole().getName())))
            errors.add("OWNER_INVALID");
        if (venues.existsByOwnerIdAndNameIgnoreCaseAndAddressIgnoreCase(
                r.getOwnerId(), r.getName(), r.getAddress())) errors.add("VENUE_EXISTS");
        return List.copyOf(errors);
    }

    public List<String> validateForActor(Actor actor, List<String> row) {
        return scope.run(actor, importPermission(), true, () -> check(actor, row));
    }

    public void writeForActor(Actor actor, List<String> row) {
        scope.run(
                actor,
                importPermission(),
                true,
                () -> {
                    var r = request(row);
                    if (!scope.admin() && r.getOwnerId() != actor.id())
                        throw new SecurityException("VENUE_OUT_OF_SCOPE");
                    users.findLockedById(r.getOwnerId())
                            .orElseThrow(() -> new IllegalArgumentException("OWNER_INVALID"));
                    if (!check(actor, row).isEmpty())
                        throw new IllegalArgumentException("VENUE_ROW_INVALID");
                    service.createVenue(actor.id(), r);
                    return null;
                });
    }

    public void validateFilters(Map<String, String> f) {
        if (!Set.of("keyword", "status", "sportId").containsAll(f.keySet())
                || f.values().stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("INVALID_EXPORT_FILTERS");
        String status = CatalogBatchScope.optional(f, "status");
        if (status != null && !Set.of("ACTIVE", "INACTIVE", "PENDING").contains(status))
            throw new IllegalArgumentException("INVALID_EXPORT_FILTERS");
        CatalogBatchScope.filterId(f, "sportId");
    }

    public List<Map<String, Object>> exportForActor(
            Actor actor, Map<String, String> f, int page, int size) {
        validateFilters(f);
        return scope.run(
                actor,
                exportPermission(),
                false,
                () -> {
                    String keyword = f.getOrDefault("keyword", "");
                    String status = CatalogBatchScope.optional(f, "status");
                    Long sport = CatalogBatchScope.filterId(f, "sportId");
                    var rows =
                            scope.admin()
                                    ? service.searchVenues(
                                            keyword, null, null, null, sport, status, page, size,
                                            "id", "asc")
                                    : scope.owner()
                                            ? service.searchOwnedVenues(
                                                    actor.id(),
                                                    keyword,
                                                    status,
                                                    sport,
                                                    page,
                                                    size,
                                                    "id",
                                                    "asc")
                                            : service.searchAssignedVenues(
                                                    actor.id(), keyword, status, sport, page, size);
                    return rows.getContent().stream().map(VenueBatchResource::values).toList();
                });
    }

    static Map<String, Object> values(VenueResponse v) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", v.getId());
        r.put("ownerId", v.getOwnerId());
        r.put("ownerUsername", v.getOwnerUsername());
        r.put("name", v.getName());
        r.put("address", v.getAddress());
        r.put("ward", v.getWard());
        r.put("district", v.getDistrict());
        r.put("city", v.getCity());
        r.put("phone", v.getPhone());
        r.put("openTime", v.getOpenTime());
        r.put("closeTime", v.getCloseTime());
        r.put("description", CatalogExportText.description(v.getDescription()));
        r.put("status", v.getStatus());
        return r;
    }
}
