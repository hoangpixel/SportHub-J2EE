package com.sporthub.exception;

import com.sporthub.controller.BookingController;
import com.sporthub.controller.PaymentController;
import com.sporthub.controller.ReviewController;
import com.sporthub.controller.VoucherController;
import com.sporthub.dto.response.ErrorResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(
        assignableTypes = {
            BookingController.class,
            PaymentController.class,
            ReviewController.class,
            VoucherController.class,
            com.sporthub.controller.PaymentManagementController.class,
            com.sporthub.controller.ReviewManagementController.class,
            com.sporthub.controller.BookingQuoteController.class,
            com.sporthub.controller.CourtReservationsController.class,
            com.sporthub.controller.DashboardController.class
        })
@Order(Ordered.HIGHEST_PRECEDENCE)
public class BookingApiExceptionHandler {
    public record QuoteConflict(
            int status,
            String code,
            String message,
            com.sporthub.dto.response.BookingQuoteResponse currentQuote) {}

    @ExceptionHandler(BookingQuoteChangedException.class)
    public ResponseEntity<QuoteConflict> quoteChanged(BookingQuoteChangedException failure) {
        return ResponseEntity.status(409)
                .body(
                        new QuoteConflict(
                                409,
                                "QUOTE_CHANGED",
                                failure.getMessage(),
                                failure.getCurrentQuote()));
    }

    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> conflictingIdentity(
            org.springframework.dao.DataIntegrityViolationException failure) {
        return ResponseEntity.status(409)
                .body(
                        new ErrorResponse(
                                409,
                                "Request identity or booking data conflicts; retry the original request"));
    }

    @ExceptionHandler({
        MethodArgumentTypeMismatchException.class,
        MissingServletRequestParameterException.class
    })
    public ResponseEntity<ErrorResponse> invalidParameter(Exception exception) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse(400, "Invalid request parameter"));
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> locked(PessimisticLockingFailureException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse(409, "Booking is being updated; please retry"));
    }
}
