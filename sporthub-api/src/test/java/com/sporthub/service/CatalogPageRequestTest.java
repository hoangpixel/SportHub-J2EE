package com.sporthub.service;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CatalogPageRequestTest {
    private final Set<String> fields = Set.of("id", "name");

    @Test
    void validPaginationAndSortingArePreserved() {
        var result = CatalogPageRequest.of(2, 12, "name", "asc", fields);
        assertEquals(2, result.getPageNumber());
        assertEquals(12, result.getPageSize());
        assertEquals(Sort.Direction.ASC, result.getSort().getOrderFor("name").getDirection());
    }

    @Test
    void invalidPaginationIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> CatalogPageRequest.of(-1, 12, "id", "asc", fields));
        assertThrows(
                IllegalArgumentException.class,
                () -> CatalogPageRequest.of(0, 0, "id", "asc", fields));
        assertThrows(
                IllegalArgumentException.class,
                () -> CatalogPageRequest.of(0, 101, "id", "asc", fields));
    }

    @Test
    void invalidSortIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> CatalogPageRequest.of(0, 10, "owner.passwordHash", "asc", fields));
        assertThrows(
                IllegalArgumentException.class,
                () -> CatalogPageRequest.of(0, 10, "id", "invalid", fields));
    }
}
