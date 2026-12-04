package com.sporthub.batch.catalog;

import com.sporthub.batch.shared.BatchResource;
import com.sporthub.constant.Permissions;
import com.sporthub.dto.request.CourtRequest;
import com.sporthub.entity.Court;
import com.sporthub.repository.*;
import com.sporthub.service.CourtService;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

@Component
public class CourtBatchResource implements BatchResource {
    private final CatalogBatchScope scope;
    private final CourtService service;
    private final CourtRepository courts;
    private final VenueRepository venues;
    private final SportRepository sports;
    private final Validator validator;

    public CourtBatchResource(
            CatalogBatchScope scope,
            CourtService service,
            CourtRepository courts,
            VenueRepository venues,
            SportRepository sports,
            Validator validator) {
        this.scope = scope;
        this.service = service;
        this.courts = courts;
        this.venues = venues;
        this.sports = sports;
        this.validator = validator;
    }

    public String id() {
        return "COURT";
    }

    public String importPermission() {
        return Permissions.MANAGE_OWN_COURTS;
    }

    public String exportPermission() {
        return Permissions.VIEW_COURTS;
    }

    public List<String> importColumns() {
        return List.of(
                "venueId",
                "sportId",
                "name",
                "courtType",
                "capacity",
                "pricePerHour",
                "peakPricePerHour",
                "peakStartTime",
                "peakEndTime",
                "description");
    }

    public Set<String> exportColumns() {
        return Set.of(
                "id",
                "venueId",
                "venueName",
                "sportId",
                "sportName",
                "name",
                "courtType",
                "capacity",
                "pricePerHour",
                "peakPricePerHour",
                "peakStartTime",
                "peakEndTime",
                "description",
                "status");
    }

    public List<String> instructions() {
        return List.of(
                "Chỉ tạo sân mới. Lịch tuần và bảng giá được tạo bởi cùng nghiệp vụ tạo sân trên giao diện.",
                "venueId và sportId phải tồn tại; cơ sở cần hoạt động và có giờ mở/đóng hợp lệ. Giá VND không có dấu phân cách; giờ dùng HH:mm.",
                "Chủ sân chỉ nhập vào cơ sở mình quản lý và đủ điều kiện hợp đồng. Nhân viên chỉ xuất dữ liệu trong phân công.");
    }

    public List<String> duplicateKeys(List<String> row) {
        if (row.size() != 10) return List.of();
        try {
            return List.of(
                    "COURT:"
                            + CatalogBatchScope.id(row.get(0))
                            + ":"
                            + CatalogBatchScope.key(row.get(2)));
        } catch (RuntimeException invalid) {
            return List.of();
        }
    }

    private CourtRequest request(List<String> row) {
        if (row.size() != 10) throw new IllegalArgumentException("COLUMN_COUNT");
        var r = new CourtRequest();
        r.setVenueId(CatalogBatchScope.id(row.get(0)));
        r.setSportId(CatalogBatchScope.id(row.get(1)));
        r.setName(row.get(2).trim());
        r.setCourtType(row.get(3).trim());
        r.setCapacity(Integer.valueOf(row.get(4).trim()));
        if (!row.get(5).matches("[0-9]+(?:\\.[0-9]{1,2})?")
                || !row.get(6).matches("[0-9]+(?:\\.[0-9]{1,2})?"))
            throw new IllegalArgumentException("COURT_FORMAT_INVALID");
        r.setPricePerHour(new BigDecimal(row.get(5)));
        r.setPeakPricePerHour(new BigDecimal(row.get(6)));
        if (!row.get(7).matches("[0-9]{2}:[0-9]{2}") || !row.get(8).matches("[0-9]{2}:[0-9]{2}"))
            throw new IllegalArgumentException("COURT_FORMAT_INVALID");
        r.setPeakStartTime(LocalTime.parse(row.get(7)));
        r.setPeakEndTime(LocalTime.parse(row.get(8)));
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

    private List<String> check(List<String> row) {
        if (row.size() != 10) return List.of("COLUMN_COUNT");
        CourtRequest r;
        try {
            r = request(row);
        } catch (RuntimeException invalid) {
            return List.of("COURT_FORMAT_INVALID");
        }
        var errors = new TreeSet<String>();
        if (!validator.validate(r).isEmpty() || r.getDescription().length() > 10000)
            errors.add("COURT_FORMAT_INVALID");
        var venue = venues.findById(r.getVenueId());
        if (venue.isEmpty()) return List.of("VENUE_INVALID");
        try {
            scope.requireVenue(r.getVenueId());
        } catch (SecurityException denied) {
            return List.of("VENUE_OUT_OF_SCOPE");
        }
        var v = venue.get();
        if (!"ACTIVE".equals(v.getStatus())
                || v.getOpenTime() == null
                || v.getCloseTime() == null
                || !v.getOpenTime().isBefore(v.getCloseTime())) errors.add("VENUE_INVALID");
        if (sports.findById(r.getSportId())
                .filter(s -> s.getStatus() == com.sporthub.enums.SportStatus.ACTIVE)
                .isEmpty()) errors.add("SPORT_INVALID");
        if (courts.existsByVenueIdAndNameIgnoreCase(r.getVenueId(), r.getName()))
            errors.add("COURT_EXISTS");
        return List.copyOf(errors);
    }

    public List<String> validateForActor(Actor actor, List<String> row) {
        return scope.run(actor, importPermission(), true, () -> check(row));
    }

    public void writeForActor(Actor actor, List<String> row) {
        scope.run(
                actor,
                importPermission(),
                true,
                () -> {
                    var r = request(row);
                    scope.requireVenue(r.getVenueId());
                    venues.findForStaffUpdate(r.getVenueId())
                            .orElseThrow(() -> new IllegalArgumentException("VENUE_INVALID"));
                    if (!check(row).isEmpty())
                        throw new IllegalArgumentException("COURT_ROW_INVALID");
                    service.createCourt(actor.id(), r);
                    return null;
                });
    }

    public void validateFilters(Map<String, String> f) {
        if (!Set.of("keyword", "status", "sportId", "venueId").containsAll(f.keySet())
                || f.values().stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("INVALID_EXPORT_FILTERS");
        String status = CatalogBatchScope.optional(f, "status");
        if (status != null && !Set.of("AVAILABLE", "MAINTENANCE", "INACTIVE").contains(status))
            throw new IllegalArgumentException("INVALID_EXPORT_FILTERS");
        CatalogBatchScope.filterId(f, "sportId");
        CatalogBatchScope.filterId(f, "venueId");
    }

    public List<Map<String, Object>> exportForActor(
            Actor actor, Map<String, String> f, int page, int size) {
        validateFilters(f);
        return scope.run(
                actor,
                exportPermission(),
                false,
                () -> {
                    var ids =
                            scope.admin()
                                    ? List.<Long>of()
                                    : scope.owner()
                                            ? venues.findByOwner_Id(actor.id()).stream()
                                                    .map(v -> v.getId())
                                                    .toList()
                                            : scope.staffVenues(actor.id());
                    if (!scope.admin() && ids.isEmpty()) return List.of();
                    return courts
                            .searchBatchScoped(
                                    scope.admin(),
                                    ids.isEmpty() ? List.of(-1L) : ids,
                                    f.getOrDefault("keyword", ""),
                                    CatalogBatchScope.filterId(f, "sportId"),
                                    CatalogBatchScope.filterId(f, "venueId"),
                                    CatalogBatchScope.optional(f, "status"),
                                    PageRequest.of(page, size, Sort.by("id")))
                            .getContent()
                            .stream()
                            .map(CourtBatchResource::values)
                            .toList();
                });
    }

    static Map<String, Object> values(Court c) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", c.getId());
        r.put("venueId", c.getVenue().getId());
        r.put("venueName", c.getVenue().getName());
        r.put("sportId", c.getSport().getId());
        r.put("sportName", c.getSport().getName());
        r.put("name", c.getName());
        r.put("courtType", c.getCourtType());
        r.put("capacity", c.getCapacity());
        r.put("pricePerHour", c.getPricePerHour());
        r.put("peakPricePerHour", c.getPeakPricePerHour());
        r.put("peakStartTime", c.getPeakStartTime());
        r.put("peakEndTime", c.getPeakEndTime());
        r.put("description", CatalogExportText.description(c.getDescription()));
        r.put("status", c.getStatus());
        return r;
    }
}
