package com.sporthub.controller;

import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.UserRepository;
import com.sporthub.service.OpenPlayService;
import com.sporthub.service.OpenPlayService.Session;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/open-play")
@RequiredArgsConstructor
public class OpenPlayController {
    private final OpenPlayService service;
    private final UserRepository users;

    @GetMapping
    public List<Session> list(Authentication actor) {
        return service.list(actor == null ? null : active(actor));
    }

    @GetMapping("/my-bookings")
    public List<OpenPlayService.BookingOption> myBookings(Authentication actor) {
        return service.myBookings(active(actor));
    }

    @GetMapping("/{id}")
    public Session get(@PathVariable long id, Authentication actor) {
        return service.get(id, actor == null ? null : active(actor));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CREATE_BOOKING')")
    public Session publish(@Valid @RequestBody PublishRequest request, Authentication actor) {
        return service.publish(
                active(actor),
                new OpenPlayService.Publish(
                        request.bookingCode(),
                        request.title(),
                        request.description(),
                        request.level(),
                        request.capacity(),
                        request.joinDeadline(),
                        request.bookingId(),
                        request.existingGroupSize(),
                        request.feePerPersonVnd()));
    }

    @PostMapping("/{id}/participants")
    public Session join(@PathVariable long id, Authentication actor) {
        return service.participate(id, active(actor), true);
    }

    @DeleteMapping("/{id}/participants")
    public Session leave(@PathVariable long id, Authentication actor) {
        return service.participate(id, active(actor), false);
    }

    private long active(Authentication actor) {
        if (actor == null) throw new ForbiddenException("Vui lòng đăng nhập.");
        return users.findByUsername(actor.getName())
                .filter(user -> user.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new ForbiddenException("Tài khoản không hoạt động."))
                .getId();
    }

    public record PublishRequest(
            @Size(max = 40) String bookingCode,
            @NotBlank @Size(max = 150) String title,
            @Size(max = 500) String description,
            @NotNull @Pattern(regexp = "BEGINNER|INTERMEDIATE|ADVANCED|ANY") String level,
            @NotNull @Min(2) @Max(100) Integer capacity,
            LocalDateTime joinDeadline,
            @Positive Long bookingId,
            @Min(1) @Max(100) Integer existingGroupSize,
            @Min(0) @Max(9999999999L) Long feePerPersonVnd) {}
}
