package com.sporthub.controller;

import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthubrank.persistence.RankPersistenceException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(assignableTypes = SeasonRegistrationV2Controller.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SeasonRegistrationV2Errors {
    private static final java.util.Set<String> PUBLIC_REGISTRATION_CONFLICTS =
            java.util.Set.of(
                    "REGISTRATION_NOT_OPEN_YET",
                    "REGISTRATION_WINDOW_ENDED",
                    "REGISTRATION_CLOSED",
                    "INVALID_REGISTRATION_WINDOW",
                    "TEAM_SPORT_INACTIVE",
                    "TEAM_SPORT_MISMATCH",
                    "TEAM_OWNER_INACTIVE",
                    "ACTIVE_SEASON_REQUIRED",
                    "BOUND_SEASON_NOT_ACTIVE",
                    "TOURNAMENT_OUTSIDE_SEASON",
                    "PAYMENT_UNSUPPORTED",
                    "MEMBERSHIP_INVENTORY_CHANGED",
                    "NOMINEE_INACTIVE",
                    "NOMINEE_MEMBERSHIP_NOT_ACTIVE",
                    "INCOMPLETE_MEMBERSHIP",
                    "EXISTING_RANK_REQUIRED",
                    "EXACT_SEASON_ENROLLMENT_REQUIRED",
                    "EXISTING_RANK_ENROLLMENT_REQUIRED",
                    "PLAYER_OUTSIDE_RATING_BOUNDS",
                    "DUPLICATE_REGISTRATION");

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> authentication() {
        return error(401, "WORKFLOW_AUTHENTICATION_REQUIRED");
    }

    @ExceptionHandler({
        IllegalArgumentException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ErrorResponse> input() {
        return error(400, "INVALID_WORKFLOW_COMMAND");
    }

    @ExceptionHandler({SecurityException.class, AccessDeniedException.class})
    public ResponseEntity<ErrorResponse> forbidden() {
        return error(403, "WORKFLOW_FORBIDDEN");
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> missing() {
        return error(404, "WORKFLOW_NOT_FOUND");
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ErrorResponse> conflict(ConflictException failure) {
        String code = failure.getMessage();
        return error(
                409,
                code != null && PUBLIC_REGISTRATION_CONFLICTS.contains(code)
                        ? code
                        : "WORKFLOW_CONFLICT");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> unavailable(ResponseStatusException failure) {
        return failure.getStatusCode().value() == 503
                ? error(503, "WORKFLOW_RUNTIME_NOT_READY")
                : internal();
    }

    @ExceptionHandler(RankPersistenceException.class)
    public ResponseEntity<ErrorResponse> persistence(RankPersistenceException failure) {
        return switch (failure.kind()) {
            case DUPLICATE_KEY, CONSTRAINT -> error(409, "WORKFLOW_CONSTRAINT_CONFLICT");
            case MISSING_SCHEMA -> error(503, "WORKFLOW_SCHEMA_NOT_READY");
            case DEADLOCK, LOCK_TIMEOUT -> error(503, "WORKFLOW_TRANSACTION_UNAVAILABLE");
            case OTHER -> internal();
        };
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> internal() {
        return error(500, "WORKFLOW_REQUEST_FAILED");
    }

    private ResponseEntity<ErrorResponse> error(int status, String code) {
        return ResponseEntity.status(status).body(new ErrorResponse(status, code));
    }
}
