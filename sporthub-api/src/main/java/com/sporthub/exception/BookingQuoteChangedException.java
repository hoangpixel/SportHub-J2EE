package com.sporthub.exception;

import com.sporthub.dto.response.BookingQuoteResponse;

public class BookingQuoteChangedException extends RuntimeException {
    private final BookingQuoteResponse currentQuote;

    public BookingQuoteChangedException(BookingQuoteResponse quote) {
        super("Booking quote changed; review the current quote and confirm again");
        currentQuote = quote;
    }

    public BookingQuoteResponse getCurrentQuote() {
        return currentQuote;
    }
}
