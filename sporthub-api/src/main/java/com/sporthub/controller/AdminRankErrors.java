package com.sporthub.controller;

import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.exception.ResourceNotFoundException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = AdminRankController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AdminRankErrors {
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> auth() {
        return error(401, "RANK_AUTHENTICATION_REQUIRED");
    }

    @ExceptionHandler({IllegalArgumentException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ErrorResponse> input() {
        return error(400, "INVALID_RANK_REQUEST");
    }

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ErrorResponse> denied() {
        return error(403, "RANK_READ_FORBIDDEN");
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> missing() {
        return error(404, "RANK_NOT_FOUND");
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    public ResponseEntity<ErrorResponse> unavailable() {
        return error(503, "RANK_READ_UNAVAILABLE");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> failure() {
        return error(500, "RANK_READ_FAILED");
    }

    private ResponseEntity<ErrorResponse> error(int status, String code) {
        return ResponseEntity.status(status).body(new ErrorResponse(status, code));
    }
}
