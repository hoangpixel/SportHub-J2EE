package com.sporthub.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.google.api.client.googleapis.auth.oauth2.*;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.json.webtoken.JsonWebSignature;
import java.security.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.BadCredentialsException;

class GoogleTokenVerifierTest {
    GoogleTokenVerifier verifier;
    KeyPair key;
    GoogleIdToken.Payload claims;

    @BeforeEach
    void setup() throws Exception {
        key = KeyPairGenerator.getInstance("RSA").generateKeyPair();
        var keys = mock(GooglePublicKeysManager.class);
        when(keys.getJsonFactory()).thenReturn(GsonFactory.getDefaultInstance());
        when(keys.getPublicKeys()).thenReturn(List.of(key.getPublic()));
        verifier =
                new GoogleTokenVerifier(
                        "sporthub-client",
                        new GoogleIdTokenVerifier.Builder(keys)
                                .setAudience(List.of("sporthub-client"))
                                .setAcceptableTimeSkewSeconds(300)
                                .build());
        claims = new GoogleIdToken.Payload();
        claims.setIssuer("https://accounts.google.com");
        claims.setAudience("sporthub-client");
        claims.setSubject("google-user");
        claims.setEmail("u@gmail.com");
        claims.setEmailVerified(true);
        claims.setIssuedAtTimeSeconds(System.currentTimeMillis() / 1000 - 10);
        claims.setExpirationTimeSeconds(System.currentTimeMillis() / 1000 + 600);
    }

    String signed(PrivateKey k) throws Exception {
        return JsonWebSignature.signUsingRsaSha256(
                k,
                GsonFactory.getDefaultInstance(),
                new JsonWebSignature.Header().setAlgorithm("RS256"),
                claims);
    }

    @Test
    void verifiesValidSignature() throws Exception {
        assertEquals("google-user", verifier.verify(signed(key.getPrivate())).getSubject());
    }

    @Test
    void rejectsExpiredToken() throws Exception {
        claims.setExpirationTimeSeconds(System.currentTimeMillis() / 1000 - 1);
        String raw = signed(key.getPrivate());
        assertThrows(BadCredentialsException.class, () -> verifier.verify(raw));
    }

    @Test
    void rejectsWrongAudience() throws Exception {
        claims.setAudience("attacker");
        String raw = signed(key.getPrivate());
        assertThrows(BadCredentialsException.class, () -> verifier.verify(raw));
    }

    @Test
    void rejectsWrongIssuer() throws Exception {
        claims.setIssuer("https://attacker.test");
        String raw = signed(key.getPrivate());
        assertThrows(BadCredentialsException.class, () -> verifier.verify(raw));
    }

    @Test
    void rejectsForgedSignature() throws Exception {
        String raw = signed(KeyPairGenerator.getInstance("RSA").generateKeyPair().getPrivate());
        assertThrows(BadCredentialsException.class, () -> verifier.verify(raw));
    }

    @Test
    void rejectsUnverifiedEmail() throws Exception {
        claims.setEmailVerified(false);
        String raw = signed(key.getPrivate());
        assertThrows(BadCredentialsException.class, () -> verifier.verify(raw));
    }

    @Test
    void rejectsMissingSubject() throws Exception {
        claims.setSubject("");
        String raw = signed(key.getPrivate());
        assertThrows(BadCredentialsException.class, () -> verifier.verify(raw));
    }

    @Test
    void acceptsSmallClockSkewButStillChecksSignature() throws Exception {
        claims.setIssuedAtTimeSeconds(System.currentTimeMillis() / 1000 + 60);
        assertEquals("google-user", verifier.verify(signed(key.getPrivate())).getSubject());
    }

    @Test
    void rejectsLargeClockSkew() throws Exception {
        claims.setIssuedAtTimeSeconds(System.currentTimeMillis() / 1000 + 601);
        String raw = signed(key.getPrivate());
        assertThrows(BadCredentialsException.class, () -> verifier.verify(raw));
    }

    @Test
    void rejectsMalformedToken() {
        assertThrows(BadCredentialsException.class, () -> verifier.verify("not-a-jwt"));
    }
}
