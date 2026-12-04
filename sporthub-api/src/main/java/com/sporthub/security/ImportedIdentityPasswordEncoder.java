package com.sporthub.security;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public final class ImportedIdentityPasswordEncoder extends BCryptPasswordEncoder {
    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        if (rawPassword == null || encodedPassword == null) return false;
        if (encodedPassword.startsWith("$2")) return super.matches(rawPassword, encodedPassword);
        if (encodedPassword.length() > 2048) return false;
        try {
            byte[] payload = Base64.getDecoder().decode(encodedPassword);
            if (payload.length == 49 && payload[0] == 0) {
                return verify(rawPassword, payload, 1, 16, 1000, "PBKDF2WithHmacSHA1");
            }
            if (payload.length < 45 || payload[0] != 1) return false;
            var header = ByteBuffer.wrap(payload);
            header.get();
            int prf = header.getInt();
            int iterations = header.getInt();
            int saltLength = header.getInt();
            String algorithm =
                    switch (prf) {
                        case 0 -> "PBKDF2WithHmacSHA1";
                        case 1 -> "PBKDF2WithHmacSHA256";
                        case 2 -> "PBKDF2WithHmacSHA512";
                        default -> null;
                    };
            if (algorithm == null
                    || iterations < 1
                    || iterations > 1_000_000
                    || saltLength < 16
                    || saltLength > 128
                    || payload.length - 13 - saltLength < 16
                    || payload.length - 13 - saltLength > 128) return false;
            return verify(rawPassword, payload, 13, saltLength, iterations, algorithm);
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private boolean verify(
            CharSequence password,
            byte[] payload,
            int offset,
            int saltLength,
            int iterations,
            String algorithm) {
        byte[] salt = Arrays.copyOfRange(payload, offset, offset + saltLength);
        byte[] expected = Arrays.copyOfRange(payload, offset + saltLength, payload.length);
        char[] characters = password.toString().toCharArray();
        var key = new PBEKeySpec(characters, salt, iterations, expected.length * 8);
        Arrays.fill(characters, '\0');
        try {
            byte[] actual =
                    SecretKeyFactory.getInstance(algorithm).generateSecret(key).getEncoded();
            try {
                return MessageDigest.isEqual(expected, actual);
            } finally {
                Arrays.fill(actual, (byte) 0);
            }
        } catch (GeneralSecurityException invalid) {
            return false;
        } finally {
            key.clearPassword();
        }
    }
}
