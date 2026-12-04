package com.sporthub.batch;

import com.sporthub.batch.catalog.*;
import com.sporthub.batch.shared.*;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.security.*;
import com.sporthub.service.*;
import jakarta.validation.Validation;
import java.time.LocalTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.data.domain.*;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CatalogBatchResourceTest {
    static final jakarta.validation.ValidatorFactory VALIDATION =
            Validation.buildDefaultValidatorFactory();
    BatchAccess access = mock(BatchAccess.class);
    CustomUserDetailsService details = mock(CustomUserDetailsService.class);
    ContractScope contracts = mock(ContractScope.class);
    CatalogBatchScope scope = new CatalogBatchScope(access, details, contracts);
    VenueRepository venues = mock(VenueRepository.class);
    CourtRepository courts = mock(CourtRepository.class);
    UserRepository users = mock(UserRepository.class);
    SportRepository sports = mock(SportRepository.class);
    VenueService venueService = mock(VenueService.class);
    CourtService courtService = mock(CourtService.class);
    VenueBatchResource venueResource =
            new VenueBatchResource(scope, venueService, venues, users, VALIDATION.getValidator());
    CourtBatchResource courtResource =
            new CourtBatchResource(
                    scope, courtService, courts, venues, sports, VALIDATION.getValidator());
    BatchResource.Actor actor = new BatchResource.Actor(7, "operator");
    List<String> venueRow =
            List.of(
                    "7",
                    " Cơ sở mới ",
                    " 123 Nguyễn Huệ ",
                    "",
                    "",
                    "Hồ Chí Minh",
                    "0901234567",
                    "06:00",
                    "22:00",
                    "");
    List<String> courtRow =
            List.of("11", "2", " Sân 1 ", "Thảm", "4", "100000", "150000", "17:00", "21:00", "");

    @BeforeEach
    void setup() {
        when(access.require(eq("operator"), anyString())).thenReturn(7L);
        role("OWNER");
        var role = new Role();
        role.setName("OWNER");
        var owner = new User();
        owner.setId(7L);
        var ur = new UserRole();
        ur.setUser(owner);
        ur.setRole(role);
        owner.getUserRoles().add(ur);
        when(users.findById(7L)).thenReturn(Optional.of(owner));
        when(users.findLockedById(7L)).thenReturn(Optional.of(owner));
        var venue = new Venue();
        venue.setId(11L);
        venue.setOwner(owner);
        venue.setName("Cơ sở A");
        venue.setOpenTime(LocalTime.of(6, 0));
        venue.setCloseTime(LocalTime.of(22, 0));
        when(venues.findById(11L)).thenReturn(Optional.of(venue));
        when(venues.findForStaffUpdate(11L)).thenReturn(Optional.of(venue));
        var sport = new Sport();
        sport.setId(2L);
        sport.setName("Cầu lông");
        when(sports.findById(2L)).thenReturn(Optional.of(sport));
        when(contracts.venueAllowed(any(), eq(11L))).thenReturn(true);
    }

    void role(String role) {
        when(details.loadUserByUsername("operator"))
                .thenReturn(
                        new CustomUserDetails(
                                7L,
                                "operator",
                                "e@test",
                                "",
                                true,
                                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @AfterEach
    void clean() {
        SecurityContextHolder.clearContext();
    }

    @AfterAll
    static void close() {
        VALIDATION.close();
    }

    @Test
    void csvCreatesUsingExistingServicesAndLocksScopeBeforeWrite() {
        assertTrue(venueResource.validateForActor(actor, venueRow).isEmpty());
        venueResource.writeForActor(actor, venueRow);
        var v = org.mockito.ArgumentCaptor.forClass(com.sporthub.dto.request.VenueRequest.class);
        verify(venueService).createVenue(eq(7L), v.capture());
        assertEquals("Cơ sở mới", v.getValue().getName());
        assertEquals("0901234567", v.getValue().getPhone());
        verify(users).findLockedById(7L);
        assertTrue(courtResource.validateForActor(actor, courtRow).isEmpty());
        courtResource.writeForActor(actor, courtRow);
        var c = org.mockito.ArgumentCaptor.forClass(com.sporthub.dto.request.CourtRequest.class);
        verify(courtService).createCourt(eq(7L), c.capture());
        assertEquals("Sân 1", c.getValue().getName());
        assertEquals("100000", c.getValue().getPricePerHour().toPlainString());
        verify(venues).findForStaffUpdate(11L);
    }

    @Test
    void duplicateChecksRepeatAfterPreviewAndRejectWithoutWriting() {
        assertTrue(courtResource.validateForActor(actor, courtRow).isEmpty());
        when(courts.existsByVenueIdAndNameIgnoreCase(11L, "Sân 1")).thenReturn(true);
        assertEquals(List.of("COURT_EXISTS"), courtResource.validateForActor(actor, courtRow));
        assertThrows(
                IllegalArgumentException.class, () -> courtResource.writeForActor(actor, courtRow));
        when(venues.existsByOwnerIdAndNameIgnoreCaseAndAddressIgnoreCase(
                        7L, "Cơ sở mới", "123 Nguyễn Huệ"))
                .thenReturn(true);
        assertThrows(
                IllegalArgumentException.class, () -> venueResource.writeForActor(actor, venueRow));
        verifyNoInteractions(venueService, courtService);
    }

    @Test
    void normalizedFileKeysAndPriceHourValidation() {
        var changed = new ArrayList<>(courtRow);
        changed.set(2, "sân 1");
        assertEquals(courtResource.duplicateKeys(courtRow), courtResource.duplicateKeys(changed));
        for (String invalid : List.of("-1", "1e5", "1,000", "100.123", "")) {
            changed = new ArrayList<>(courtRow);
            changed.set(5, invalid);
            assertFalse(courtResource.validateForActor(actor, changed).isEmpty());
        }
        changed = new ArrayList<>(courtRow);
        changed.set(7, "22:00");
        changed.set(8, "17:00");
        assertFalse(courtResource.validateForActor(actor, changed).isEmpty());
        var vr = new ArrayList<>(venueRow);
        vr.set(8, "05:00");
        assertFalse(venueResource.validateForActor(actor, vr).isEmpty());
    }

    @Test
    void foreignOwnerVenueInactiveSportAndStaffImportsFailClosed() {
        var row = new ArrayList<>(venueRow);
        row.set(0, "8");
        assertEquals(List.of("VENUE_OUT_OF_SCOPE"), venueResource.validateForActor(actor, row));
        assertThrows(SecurityException.class, () -> venueResource.writeForActor(actor, row));
        when(contracts.venueAllowed(any(), eq(11L))).thenReturn(false);
        assertEquals(
                List.of("VENUE_OUT_OF_SCOPE"), courtResource.validateForActor(actor, courtRow));
        assertThrows(SecurityException.class, () -> courtResource.writeForActor(actor, courtRow));
        when(contracts.venueAllowed(any(), eq(11L))).thenReturn(true);
        sports.findById(2L).orElseThrow().setStatus(com.sporthub.enums.SportStatus.INACTIVE);
        assertTrue(courtResource.validateForActor(actor, courtRow).contains("SPORT_INVALID"));
        role("STAFF");
        assertThrows(
                SecurityException.class, () -> courtResource.validateForActor(actor, courtRow));
        verifyNoInteractions(venueService, courtService);
    }

    @Test
    void workerRechecksPermissionIdentityEntitlementAndRestoresContextOnFailure() {
        var original = SecurityContextHolder.getContext();
        assertThrows(
                IllegalStateException.class,
                () ->
                        scope.run(
                                actor,
                                "CREATE_VENUE",
                                true,
                                () -> {
                                    throw new IllegalStateException("REPORT_FAILURE");
                                }));
        assertSame(original, SecurityContextHolder.getContext());
        assertNull(original.getAuthentication());
        doThrow(new SecurityException()).when(contracts).requireOwner(7);
        assertThrows(SecurityException.class, () -> venueResource.writeForActor(actor, venueRow));
        when(access.require(eq("operator"), anyString())).thenReturn(8L);
        assertThrows(
                SecurityException.class,
                () -> courtResource.exportForActor(actor, Map.of(), 0, 10));
        assertThrows(SecurityException.class, () -> courtResource.write(courtRow));
        assertThrows(SecurityException.class, () -> venueResource.exportPage(Map.of(), 0, 10));
    }

    @Test
    void ownerAndStaffCourtExportApplyScopeBeforePaginationAndAcceptOnlyAllowlistedFilters() {
        var owned = venues.findById(11L).orElseThrow();
        when(venues.findByOwner_Id(7L)).thenReturn(List.of(owned));
        when(courts.searchBatchScoped(
                        anyBoolean(), anyList(), anyString(), any(), any(), any(), any()))
                .thenReturn(Page.empty());
        courtResource.exportForActor(
                actor, Map.of("venueId", "11", "sportId", "2", "status", "AVAILABLE"), 2, 10);
        verify(courts)
                .searchBatchScoped(
                        false,
                        List.of(11L),
                        "",
                        2L,
                        11L,
                        "AVAILABLE",
                        PageRequest.of(2, 10, Sort.by("id")));
        role("STAFF");
        when(contracts.staffVenues(7)).thenReturn(List.of(12L));
        courtResource.exportForActor(actor, Map.of("venueId", "11"), 0, 10);
        verify(courts)
                .searchBatchScoped(
                        false,
                        List.of(12L),
                        "",
                        null,
                        11L,
                        null,
                        PageRequest.of(0, 10, Sort.by("id")));
        assertThrows(
                IllegalArgumentException.class,
                () -> courtResource.validateFilters(Map.of("ownerId", "8")));
        assertThrows(
                IllegalArgumentException.class,
                () -> courtResource.validateFilters(Map.of("status", "ACTIVE")));
        assertThrows(
                IllegalArgumentException.class,
                () -> venueResource.validateFilters(Map.of("venueId", "11")));
    }

    @Test
    void adminExportGlobalAndStaffVenueExportDelegatesToExistingAssignments() {
        role("ADMIN");
        when(venueService.searchVenues("", null, null, null, null, null, 0, 10, "id", "asc"))
                .thenReturn(Page.empty());
        venueResource.exportForActor(actor, Map.of(), 0, 10);
        verify(venueService).searchVenues("", null, null, null, null, null, 0, 10, "id", "asc");
        role("STAFF");
        when(venueService.searchAssignedVenues(7L, "", null, null, 1, 10)).thenReturn(Page.empty());
        venueResource.exportForActor(actor, Map.of(), 1, 10);
        verify(venueService).searchAssignedVenues(7L, "", null, null, 1, 10);
    }
}
