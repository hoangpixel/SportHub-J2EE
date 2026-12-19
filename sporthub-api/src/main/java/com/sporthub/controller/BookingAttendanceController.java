package com.sporthub.controller;

import com.sporthub.security.AuthHelper;
import com.sporthub.service.BookingAttendanceService;
import com.sporthub.service.BookingCheckInCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class BookingAttendanceController {
    private static final String OPERATE =
            "hasAuthority('OPERATE_COURTS') and hasAnyRole('ADMIN','OWNER','STAFF')";
    private final BookingAttendanceService attendance;
    private final AuthHelper auth;

    public record Scan(@NotBlank @Size(max = 140) String code) {}

    public record Update(
            @Positive long bookingId,
            @NotNull LocalDate day,
            @NotNull BookingAttendanceService.Action action) {}

    @PostMapping("/bookings/{bookingId}/check-in-code")
    @PreAuthorize("hasAuthority('VIEW_OWN_BOOKINGS')")
    public ResponseEntity<BookingCheckInCode.Code> code(@PathVariable long bookingId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(attendance.customerCode(bookingId, auth.getCurrentUserId()));
    }

    @GetMapping("/operations/venues/{venueId}/attendance")
    @PreAuthorize(OPERATE)
    public List<BookingAttendanceService.Session> list(
            @PathVariable long venueId,
            Authentication actor,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate day) {
        return attendance.list(actor, venueId, day);
    }

    @PostMapping("/operations/venues/{venueId}/attendance/scan")
    @PreAuthorize(OPERATE)
    public List<BookingAttendanceService.Session> scan(
            @PathVariable long venueId, Authentication actor, @Valid @RequestBody Scan request) {
        return attendance.scan(actor, venueId, request.code());
    }

    @PutMapping("/operations/venues/{venueId}/attendance/{sessionId}")
    @PreAuthorize(OPERATE)
    public BookingAttendanceService.Session update(
            @PathVariable long venueId,
            @PathVariable long sessionId,
            Authentication actor,
            @Valid @RequestBody Update request) {
        return attendance.update(
                actor,
                auth.getCurrentUserId(),
                venueId,
                request.bookingId(),
                sessionId,
                request.day(),
                request.action());
    }
}
