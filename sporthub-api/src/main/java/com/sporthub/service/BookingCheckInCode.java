package com.sporthub.service;

import com.sporthub.exception.ConflictException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

@Component
public class BookingCheckInCode {
    private final String signingSecret;

    public BookingCheckInCode(@Value("${jwt.secret}") String signingSecret) {
        this.signingSecret = signingSecret;
    }

    public record Code(String value, Instant expiresAt) {}

    Code issue(long bookingId) {
        Instant expiry = Instant.ofEpochSecond(Instant.now().plusSeconds(300).getEpochSecond());
        String body = "sporthub-checkin-v1." + bookingId + "." + expiry.getEpochSecond();
        return new Code(
                body + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(sign(body)),
                expiry);
    }

    long read(String code) {
        String[] parts = code.split("\\.", -1);
        if (parts.length != 4 || !"sporthub-checkin-v1".equals(parts[0])) throw invalid();
        try {
            byte[] actual = Base64.getUrlDecoder().decode(parts[3]);
            if (!MessageDigest.isEqual(
                    actual, sign(String.join(".", parts[0], parts[1], parts[2])))) throw invalid();
            long booking = Long.parseLong(parts[1]);
            if (booking <= 0 || Long.parseLong(parts[2]) <= Instant.now().getEpochSecond())
                throw invalid();
            return booking;
        } catch (IllegalArgumentException malformed) {
            throw invalid();
        }
    }

    private byte[] sign(String body) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(Base64.getDecoder().decode(signingSecret), "HmacSHA256"));
            return mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Không thể ký mã QR check-in.", failure);
        }
    }

    private ConflictException invalid() {
        return new ConflictException("Mã QR check-in không hợp lệ hoặc đã hết hạn. Hãy mở mã mới.");
    }
}
