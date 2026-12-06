package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class SeasonWorkflowV2ProjectionIdentityTest {

    @Test
    void projectionRowsKeepExactIdentityAndFallbackFieldsWithoutChangingOrderingOrRatings() {
        var first = new SeasonWorkflowV2.ProjectionRow(
                "5", 1, 1200, "IRON", 600, "IRON",
                "Nguyễn Minh Anh", "minhanh", "https://example.invalid/a.png");
        var second = new SeasonWorkflowV2.ProjectionRow(
                "6", 2, 900, "BRONZE", 450, "IRON",
                null, null, null);

        var page = new SeasonWorkflowV2.Projection(List.of(first, second), 0, 20, 2);

        assertEquals(List.of("5", "6"), page.items().stream().map(SeasonWorkflowV2.ProjectionRow::userId).toList());
        assertEquals(List.of(1200, 900), page.items().stream().map(SeasonWorkflowV2.ProjectionRow::finalRating).toList());
        assertEquals(List.of(600, 450), page.items().stream().map(SeasonWorkflowV2.ProjectionRow::nextRating).toList());
        assertEquals("Nguyễn Minh Anh", first.fullName());
        assertEquals("minhanh", first.username());
        assertEquals("https://example.invalid/a.png", first.avatarUrl());
        assertNull(second.fullName());
        assertNull(second.username());
        assertNull(second.avatarUrl());
        assertEquals(0, page.page());
        assertEquals(20, page.size());
        assertEquals(2, page.total());
    }
}
