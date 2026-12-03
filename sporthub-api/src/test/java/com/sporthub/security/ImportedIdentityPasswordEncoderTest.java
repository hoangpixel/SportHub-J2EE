package com.sporthub.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class ImportedIdentityPasswordEncoderTest {
    private final ImportedIdentityPasswordEncoder encoder = new ImportedIdentityPasswordEncoder();

    // Vectors generated with .NET Rfc2898DeriveBytes, including UTF-8 non-ASCII characters.
    @ParameterizedTest
    @ValueSource(strings = {
        "AAECAwQFBgcICQoLDA0ODxDLg87YgFkNBhxo1wcDabkfKJPPY6fW27VXN9goqq+iEQ==",
        "AQAAAAEAACcQAAAAEAECAwQFBgcICQoLDA0ODxAZSIhbRUy+oa307NWgWbLMIClJQO6CLZo1OYm4m6IgqQ==",
        "AQAAAAIAAYagAAAAEAECAwQFBgcICQoLDA0ODxAaWrI3SpyrVnYgGDig2Yt8t694qIBk3S+KY3WW74ZcKg=="
    })
    void matchesAspNetIdentityHashes(String hash) {
        assertTrue(encoder.matches("Compat123!é🙂", hash));
        assertFalse(encoder.matches("wrong password", hash));
    }

    @Test void preservesBcryptEncodingAndVerification() {
        String hash = encoder.encode("Compatible123!");
        assertTrue(hash.startsWith("$2"));
        assertTrue(encoder.matches("Compatible123!", hash));
        assertFalse(encoder.matches("wrong password", hash));
    }

    @Test void rejectsMalformedAndMissingHashes() {
        assertFalse(encoder.matches("password", null));
        assertFalse(encoder.matches(null, "AQAAAAIAAYag"));
        assertFalse(encoder.matches("password", "not-a-hash"));
        assertFalse(encoder.matches("password", "AQAAAAIAAYagAAAAEA=="));
        assertFalse(encoder.matches("password", ""));
    }
}