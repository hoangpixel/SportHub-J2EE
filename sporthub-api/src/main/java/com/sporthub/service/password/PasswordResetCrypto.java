package com.sporthub.service.password;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PasswordResetCrypto {
    private final String secret;
    private final boolean enabled;
    private final SecureRandom random = new SecureRandom();

    public PasswordResetCrypto(
            @Value("${security.password-reset.hmac-secret:}") String secret,
            @Value("${security.password-reset.enabled:false}") boolean enabled) {
        this.secret = secret;
        this.enabled = enabled;
    }

    public void requireReady() {
        key();
    }

    private byte[] key() {
        try {
            byte[] bytes = Base64.getDecoder().decode(secret);
            if (!enabled || bytes.length < 32) throw new IllegalArgumentException();
            return bytes;
        } catch (IllegalArgumentException ex) {
            throw new PasswordResetFault(503);
        }
    }

    public String mac(String value) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key(), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new PasswordResetFault(503);
        }
    }

    public String otp() {
        return String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
    }

    public String grant() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String hash(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new PasswordResetFault(503);
        }
    }

    public boolean equal(String a, String b) {
        return a != null
                && b != null
                && MessageDigest.isEqual(
                        a.getBytes(StandardCharsets.US_ASCII),
                        b.getBytes(StandardCharsets.US_ASCII));
    }
}
