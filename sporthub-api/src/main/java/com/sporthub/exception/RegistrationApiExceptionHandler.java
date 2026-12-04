package com.sporthub.exception;

import com.sporthub.controller.TournamentRegistrationController;
import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.registration.RegistrationUnavailableException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = TournamentRegistrationController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RegistrationApiExceptionHandler {
    @ExceptionHandler(RegistrationUnavailableException.class)
    public ResponseEntity<ErrorResponse> unavailable(RegistrationUnavailableException exception) {
        return ResponseEntity.status(503).body(new ErrorResponse(503, exception.getMessage()));
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> locked(PessimisticLockingFailureException exception) {
        return ResponseEntity.status(409)
                .body(new ErrorResponse(409, "Registration is being updated; retry"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> invalidParameter(
            MethodArgumentTypeMismatchException exception) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse(400, "Invalid registration parameter"));
    }
}
