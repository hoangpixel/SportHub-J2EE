package com.sporthub.batch.sports;

import com.sporthub.batch.shared.BatchResource;
import com.sporthub.constant.Permissions;
import com.sporthub.dto.request.SportRequest;
import com.sporthub.repository.SportRepository;
import com.sporthub.service.SportService;
import jakarta.validation.Validator;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public final class SportBatchResource implements BatchResource {
    private final SportService service;
    private final SportRepository sports;
    private final Validator validator;

    public SportBatchResource(SportService service, SportRepository sports, Validator validator) {
        this.service = service;
        this.sports = sports;
        this.validator = validator;
    }

    public String id() {
        return "SPORT";
    }

    public List<String> importColumns() {
        return List.of("name", "description", "defaultMatchDurationMinutes");
    }

    public Set<String> exportColumns() {
        return Set.of(
                "name",
                "description",
                "defaultMatchDurationMinutes",
                "status",
                "iconUrl",
                "createdAt",
                "updatedAt");
    }

    public String importPermission() {
        return Permissions.CREATE_SPORT;
    }

    public String exportPermission() {
        return Permissions.VIEW_SPORTS;
    }

    public List<String> instructions() {
        return List.of(
                "Chỉ tạo môn thể thao mới, trạng thái hoạt động; không ghi đè môn đã có và không tải biểu tượng.",
                "Tên tối đa 100 ký tự, mô tả tối đa 500 ký tự. Thời lượng trận mặc định là số nguyên từ 1 đến 2147483647 phút.");
    }

    public List<String> duplicateKeys(List<String> row) {
        return row.size() == 3
                ? List.of("SPORT_NAME:" + row.getFirst().trim().toLowerCase(Locale.ROOT))
                : List.of();
    }

    private SportRequest request(List<String> row) {
        if (row.size() != 3) throw new IllegalArgumentException("COLUMN_COUNT");
        var request = new SportRequest();
        request.setName(row.get(0).trim());
        request.setDescription(row.get(1).isEmpty() ? null : row.get(1));
        String duration = row.get(2).trim();
        if (!duration.matches("[0-9]+"))
            throw new IllegalArgumentException("INVALID_DEFAULTMATCHDURATIONMINUTES");
        try {
            request.setDefaultMatchDurationMinutes(Integer.valueOf(duration));
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("INVALID_DEFAULTMATCHDURATIONMINUTES");
        }
        return request;
    }

    public List<String> validate(List<String> row) {
        if (row.size() != 3) return List.of("COLUMN_COUNT");
        SportRequest request;
        try {
            request = request(row);
        } catch (IllegalArgumentException invalid) {
            return List.of("INVALID_DEFAULTMATCHDURATIONMINUTES");
        }
        var errors = new TreeSet<String>();
        for (var violation : validator.validate(request))
            errors.add(
                    "INVALID_" + violation.getPropertyPath().toString().toUpperCase(Locale.ROOT));
        if (sports.existsByNameIgnoreCase(request.getName())) errors.add("SPORT_NAME_EXISTS");
        return List.copyOf(errors);
    }

    public void write(List<String> row) {

        if (!validate(row).isEmpty()) throw new IllegalArgumentException("SPORT_ROW_INVALID");
        service.createSport(request(row));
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

    public void validateFilters(Map<String, String> filters) {
        if (!Set.of("keyword").containsAll(filters.keySet())
                || filters.values().stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("INVALID_EXPORT_FILTERS");
    }

    public List<Map<String, Object>> exportPage(Map<String, String> filters, int page, int size) {
        validateFilters(filters);
        return service
                .getAllSports(filters.getOrDefault("keyword", ""), page, size)
                .getContent()
                .stream()
                .map(
                        sport -> {
                            Map<String, Object> row = new LinkedHashMap<>();
                            row.put("name", sport.getName());
                            row.put("description", sport.getDescription());
                            row.put(
                                    "defaultMatchDurationMinutes",
                                    sport.getDefaultMatchDurationMinutes());
                            row.put("status", sport.getStatus());
                            row.put("iconUrl", sport.getIconUrl());
                            row.put("createdAt", sport.getCreatedAt());
                            row.put("updatedAt", sport.getUpdatedAt());
                            return row;
                        })
                .toList();
    }
}
