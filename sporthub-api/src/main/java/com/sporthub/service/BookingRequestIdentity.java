package com.sporthub.service;

import com.sporthub.dto.request.CreateBookingRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.math.BigDecimal;
import java.util.*;

final class BookingRequestIdentity {
    private BookingRequestIdentity() {}

    static String code(UUID id) {
        return "SH" + id.toString().replace("-", "");
    }

    static String voucher(String value) {
        return value == null || value.isBlank() ? null : value.strip().toUpperCase(Locale.ROOT);
    }

    static String request(Long userId, CreateBookingRequest r) {
        return hash(
                Arrays.asList(
                        userId,
                        r.getCourtId(),
                        r.getBookingDate(),
                        r.getTimeSlotIds().stream().sorted().toList(),
                        r.getBookingType(),
                        r.getMinPlayers(),
                        r.getMaxPlayers(),
                        r.getJoinDeadline(),
                        r.getNote(),
                        voucher(r.getVoucherCode()),
                        r.getExpectedTotal(),
                        r.getRevision()));
    }

    static String hash(Object value) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            add(digest, value);
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void add(MessageDigest digest, Object value) {
        if (value instanceof Iterable<?> items) {
            digest.update((byte) '[');
            items.forEach(v -> add(digest, v));
            digest.update((byte) ']');
            return;
        }
        if (value == null) {
            digest.update((byte) 'N');
            return;
        }
        String text =
                value instanceof BigDecimal money
                        ? money.stripTrailingZeros().toPlainString()
                        : value.toString();
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        digest.update(("S" + bytes.length + ":").getBytes(StandardCharsets.UTF_8));
        digest.update(bytes);
    }
}
