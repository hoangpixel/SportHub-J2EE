package com.sporthub.controller;

import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.exception.ConflictException;
import com.sporthubrank.persistence.RankPersistenceException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Season-local mapping; no changes to shared Auth/Support exception contracts. */
@RestControllerAdvice(assignableTypes=SeasonLifecycleController.class) @Order(Ordered.HIGHEST_PRECEDENCE)
public class SeasonLifecycleErrors {
    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ErrorResponse> grant(SecurityException failure) {
        return error(403,"PERSISTED_SEASON_GRANT_REQUIRED");
    }
    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ErrorResponse> conflict(ConflictException failure) {
        // Includes the writer's typed NotReady reason; never convert unknown evidence to success.
        return error(409,failure.getMessage());
    }
    @ExceptionHandler(RankPersistenceException.class)
    public ResponseEntity<ErrorResponse> persistence(RankPersistenceException failure) {
        return switch(failure.kind()) {
            case DUPLICATE_KEY,CONSTRAINT -> error(409,"SEASON_CONSTRAINT_CONFLICT");
            case MISSING_SCHEMA -> error(503,"SEASON_SCHEMA_NOT_READY");
            case DEADLOCK,LOCK_TIMEOUT -> error(503,"SEASON_TRANSACTION_UNAVAILABLE");
            case OTHER -> error(500,"SEASON_PERSISTENCE_FAILED");
        };
    }
    private ResponseEntity<ErrorResponse> error(int status,String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(status,message));
    }
}
