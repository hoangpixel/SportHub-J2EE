package com.sporthub.batch.catalog;

import com.sporthub.dto.response.VenueResponse;
import com.sporthub.entity.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CatalogExportTextTest {
    @Test
    void hidesEmbeddedFacilitiesAndCollapsesExcelRowBreakingWhitespace() {
        String raw =
                "  Sân cầu lông\r\n thoáng mát\t\n<!--FACILITIES:{\"ts\":1795250865747,\"items\":[\"Bãi đỗ xe\",\"Wifi\"]}-->  ";
        assertEquals("Sân cầu lông thoáng mát", CatalogExportText.description(raw));
        var venue = mock(VenueResponse.class);
        when(venue.getDescription()).thenReturn(raw);
        assertEquals(
                "Sân cầu lông thoáng mát", VenueBatchResource.values(venue).get("description"));
        assertEquals(raw, venue.getDescription());
        var court = new Court();
        court.setVenue(new Venue());
        court.setSport(new Sport());
        court.setDescription(raw);
        assertEquals(
                "Sân cầu lông thoáng mát", CourtBatchResource.values(court).get("description"));
        assertEquals(raw, court.getDescription());
    }

    @Test
    void handlesEmptyRepeatedMultilineAndIncompleteMetadataWithoutTruncatingNormalDescription() {
        assertEquals("", CatalogExportText.description(null));
        assertEquals("", CatalogExportText.description("<!--FACILITIES:{\"items\":[] }-->"));
        assertEquals(
                "Sân A", CatalogExportText.description("Sân A\n<!--FACILITIES:{\n\"items\":[]}"));
        assertEquals(
                "Sân A đẹp",
                CatalogExportText.description(
                        "Sân A<!--FACILITIES:[]-->\n đẹp<!--FACILITIES:[]-->"));
        String text = "Mô tả đầy đủ " + "rộng rãi ".repeat(80);
        assertEquals(text.trim(), CatalogExportText.description(text));
    }
}
