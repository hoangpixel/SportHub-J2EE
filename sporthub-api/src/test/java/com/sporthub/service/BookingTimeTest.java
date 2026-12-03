package com.sporthub.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BookingTimeTest {
    @Test
    void serverTimestampHasDatabaseMicrosecondPrecision() {
        assertEquals(0, new BookingTime(15).now().getNano() % 1000);
    }
}
