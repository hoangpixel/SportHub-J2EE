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

@RestControllerAdvice(
        assignableTypes = {TeamMembershipController.class, TeamMembershipReadController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TeamMembershipErrors {
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> authentication() {
        return error(401, "MEMBERSHIP_AUTHENTICATION_REQUIRED");
    }

    @ExceptionHandler({
        IllegalArgumentException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ErrorResponse> input() {
        return error(400, "INVALID_MEMBERSHIP_COMMAND");
    }

    @ExceptionHandler({SecurityException.class, AccessDeniedException.class})
    public ResponseEntity<ErrorResponse> forbidden() {
        return error(403, "MEMBERSHIP_FORBIDDEN");
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> missing() {
        return error(404, "MEMBERSHIP_NOT_FOUND");
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ErrorResponse> conflict() {
        return error(409, "MEMBERSHIP_CONFLICT");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> unavailable(ResponseStatusException failure) {
        return failure.getStatusCode().value() == 503
                ? error(503, "MEMBERSHIP_RUNTIME_NOT_READY")
                : internal();
    }

    @ExceptionHandler(RankPersistenceException.class)
    public ResponseEntity<ErrorResponse> persistence(RankPersistenceException failure) {
        return switch (failure.kind()) {
            case DUPLICATE_KEY, CONSTRAINT -> error(409, "MEMBERSHIP_CONSTRAINT_CONFLICT");
            case MISSING_SCHEMA -> error(503, "MEMBERSHIP_SCHEMA_NOT_READY");
            case DEADLOCK, LOCK_TIMEOUT -> error(503, "MEMBERSHIP_TRANSACTION_UNAVAILABLE");
            case OTHER -> internal();
        };
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> internal() {
        return error(500, "MEMBERSHIP_REQUEST_FAILED");
    }

    private ResponseEntity<ErrorResponse> error(int status, String code) {
        return ResponseEntity.status(status).body(new ErrorResponse(status, code));
    }
}
