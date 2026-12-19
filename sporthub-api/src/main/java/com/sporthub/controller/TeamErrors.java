package com.sporthub.controller;

import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.exception.*;
import com.sporthubrank.persistence.RankPersistenceException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = {TeamController.class, AdminTeamController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TeamErrors {
    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> unavailable(
            org.springframework.web.server.ResponseStatusException error) {
        return error(error.getStatusCode().value(), "TEAM_LOGO_UPLOAD_UNAVAILABLE");
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> auth() {
        return error(401, "TEAM_AUTHENTICATION_REQUIRED");
    }

    @ExceptionHandler({
        IllegalArgumentException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ErrorResponse> input() {
        return error(400, "INVALID_TEAM_REQUEST");
    }

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ErrorResponse> denied() {
        return error(403, "TEAM_FORBIDDEN");
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> missing() {
        return error(404, "TEAM_NOT_FOUND");
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ErrorResponse> conflict() {
        return error(409, "TEAM_CONFLICT");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> failure(Exception failure) {
        return switch (RankPersistenceException.classify(failure)) {
            case DUPLICATE_KEY, CONSTRAINT -> error(409, "TEAM_CONSTRAINT_CONFLICT");
            case MISSING_SCHEMA, DEADLOCK, LOCK_TIMEOUT ->
                    error(503, "TEAM_PERSISTENCE_UNAVAILABLE");
            case OTHER ->
                    failure instanceof TransactionException
                            ? error(503, "TEAM_TRANSACTION_UNAVAILABLE")
                            : error(500, "TEAM_REQUEST_FAILED");
        };
    }

    private ResponseEntity<ErrorResponse> error(int status, String code) {
        return ResponseEntity.status(status).body(new ErrorResponse(status, code));
    }
}
