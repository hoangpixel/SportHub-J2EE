package com.sporthubrank.persistence;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Versioned Java receipt encoding: length-prefixed UTF-8 fields, no delimiter ambiguity.
 * Not advertised as byte-identical to the .NET JSON fingerprint. No credentials/free text logged.
 */
public final class SeasonFingerprint {
    private SeasonFingerprint() {}
    public static String hash(List<?> values) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (Object value : values) {
                byte[] bytes = String.valueOf(value).getBytes(StandardCharsets.UTF_8);
                digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array()); digest.update(bytes);
            }
            return HexFormat.of().withUpperCase().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
