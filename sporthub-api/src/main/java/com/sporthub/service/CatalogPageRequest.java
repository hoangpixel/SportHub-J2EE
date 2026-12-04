package com.sporthub.service;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.Set;

final class CatalogPageRequest {
    private CatalogPageRequest() {}

    static PageRequest of(int page, int size, String sortBy, String direction, Set<String> fields) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException(
                    "page must be non-negative and size must be between 1 and 100");
        }
        if (sortBy == null || !fields.contains(sortBy)) {
            throw new IllegalArgumentException("Unsupported sort field");
        }
        if (!"asc".equalsIgnoreCase(direction) && !"desc".equalsIgnoreCase(direction)) {
            throw new IllegalArgumentException("direction must be asc or desc");
        }
        return PageRequest.of(page, size, Sort.by(Sort.Direction.fromString(direction), sortBy));
    }
}
