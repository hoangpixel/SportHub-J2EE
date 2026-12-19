package com.sporthub.controller;

import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.exception.*;
import org.springframework.core.annotation.Order;
import org.springframework.core.Ordered;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = TournamentManagementController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TournamentManagementErrors {
    private ResponseEntity<ErrorResponse> error(int code, String key) {
        return ResponseEntity.status(code).body(new ErrorResponse(code, key));
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> auth() {
        return error(401, "TOURNAMENT_AUTHENTICATION_REQUIRED");
    }

    @ExceptionHandler({
        SecurityException.class,
        org.springframework.security.access.AccessDeniedException.class
    })
    public ResponseEntity<ErrorResponse> denied() {
        return error(403, "TOURNAMENT_MANAGEMENT_FORBIDDEN");
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ErrorResponse> forbidden(ForbiddenException failure) {
        return error(
                403,
                "TOURNAMENT_VENUE_FORBIDDEN".equals(failure.getMessage())
                        ? "TOURNAMENT_VENUE_FORBIDDEN"
                        : "TOURNAMENT_MANAGEMENT_FORBIDDEN");
    }

    @ExceptionHandler({
        IllegalArgumentException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ErrorResponse> invalid(Exception failure) {
        String code = java.util.Objects.toString(failure.getMessage(), "");
        return error(
                400,
                java.util.Set.of("UNSUPPORTED_TEAM_COUNT", "TOURNAMENT_VENUE_REQUIRED")
                                .contains(code)
                        ? code
                        : "INVALID_TOURNAMENT_FIELDS");
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> missing() {
        return error(404, "TOURNAMENT_NOT_FOUND");
    }

    @ExceptionHandler({ConflictException.class, DataIntegrityViolationException.class})
    public ResponseEntity<ErrorResponse> conflict(Exception failure) {
        if (java.util.Set.of(
                        "LIVE_MATCHES_MUST_FINISH",
                        "STALE_TOURNAMENT_OPERATION",
                        "TOURNAMENT_NOT_ONGOING",
                        "END_DATE_MUST_EXTEND_TO_TODAY_OR_LATER",
                        "TOURNAMENT_OUTSIDE_SEASON",
                        "ACTIVE_SEASON_REQUIRED",
                        "SEASON_WINDOW_EXPIRED",
                        "IMMUTABLE_SEASON_BINDING",
                        "COMMAND_ID_PAYLOAD_CONFLICT",
                        "UNRESOLVED_MATCH_STATUS")
                .contains(java.util.Objects.toString(failure.getMessage(), "")))
            return error(409, failure.getMessage());
        return error(
                409,
                "TOURNAMENT_LOCATION_UNAVAILABLE".equals(failure.getMessage())
                        ? "TOURNAMENT_LOCATION_UNAVAILABLE"
                        : "TOURNAMENT_CONFLICT_CHECK_VERSION_ACTIVITY_AND_SPORT_DURATION");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> unavailable(ResponseStatusException failure) {
        if ("TOURNAMENT_SCHEMA_NOT_READY".equals(failure.getReason()))
            return error(503, "TOURNAMENT_SCHEMA_NOT_READY");
        return error(
                503,
                "DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT".equals(failure.getReason())
                        ? "DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT"
                        : "TOURNAMENT_V6_NOT_DEPLOYED");
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> operationsUnavailable() {
        return error(503, "TOURNAMENT_SCHEMA_NOT_READY");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> internal() {
        return error(500, "TOURNAMENT_REQUEST_FAILED");
    }
}
