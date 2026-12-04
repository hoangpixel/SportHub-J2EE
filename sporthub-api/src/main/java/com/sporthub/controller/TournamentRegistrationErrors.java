package com.sporthub.controller;

import com.sporthub.dto.response.ErrorResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(
        assignableTypes = {
            TournamentRegistrationController.class,
            TournamentDiscoveryController.class
        })
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TournamentRegistrationErrors {
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> authentication() {
        return error(401, "TOURNAMENT_AUTHENTICATION_REQUIRED");
    }

    @ExceptionHandler({
        IllegalArgumentException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ErrorResponse> input() {
        return error(400, "INVALID_TOURNAMENT_REGISTRATION_COMMAND");
    }

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ErrorResponse> forbidden() {
        return error(403, "TOURNAMENT_ACCESS_FORBIDDEN");
    }

    @ExceptionHandler(com.sporthub.exception.ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> missing() {
        return error(404, "TOURNAMENT_NOT_FOUND");
    }

    @ExceptionHandler(com.sporthub.exception.ConflictException.class)
    public ResponseEntity<ErrorResponse> conflict() {
        return error(409, "TOURNAMENT_REGISTRATION_CONFLICT");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> unavailable(ResponseStatusException failure) {
        return failure.getStatusCode().value() == 503
                ? error(503, "TOURNAMENT_REGISTRATION_RUNTIME_NOT_READY")
                : internal();
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> internal() {
        return error(500, "TOURNAMENT_REGISTRATION_FAILED");
    }

    private ResponseEntity<ErrorResponse> error(int status, String code) {
        return ResponseEntity.status(status).body(new ErrorResponse(status, code));
    }
}
