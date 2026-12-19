package com.sporthub.security;

import com.google.api.client.googleapis.auth.oauth2.*;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.sporthub.exception.GoogleAuthenticationException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;

@Component
public class GoogleTokenVerifier {
    private final GoogleIdTokenVerifier verifier;
    private final String clientId;

    @org.springframework.beans.factory.annotation.Autowired
    public GoogleTokenVerifier(@Value("${google.client-id:}") String clientId) {
        this.clientId = clientId;
        verifier =
                new GoogleIdTokenVerifier.Builder(
                                new NetHttpTransport(), GsonFactory.getDefaultInstance())
                        .setAudience(List.of(clientId))
                        .setAcceptableTimeSkewSeconds(300)
                        .build();
    }

    GoogleTokenVerifier(String clientId, GoogleIdTokenVerifier verifier) {
        this.clientId = clientId;
        this.verifier = verifier;
    }

    public GoogleIdToken.Payload verify(String raw) {
        if (clientId.isBlank())
            throw new IllegalArgumentException("Google Login chưa được cấu hình trên máy chủ.");
        try {
            GoogleIdToken token = GoogleIdToken.parse(GsonFactory.getDefaultInstance(), raw);
            validate(token.getPayload());
            if (token.getPayload().getIssuedAtTimeSeconds() == null
                    || token.getPayload().getIssuedAtTimeSeconds()
                            > System.currentTimeMillis() / 1000 + 300)
                throw new GoogleAuthenticationException(
                        "Đồng hồ máy chủ lệch quá 5 phút so với Google. Vui lòng đồng bộ giờ Windows.");
            if (!verifier.verify(token)) {
                long issuedDelta =
                        token.getPayload().getIssuedAtTimeSeconds()
                                - System.currentTimeMillis() / 1000;
                org.slf4j.LoggerFactory.getLogger(GoogleTokenVerifier.class)
                        .warn(
                                "Google verification rejected; issuedAt deltaSeconds={}, audienceMatches=true,"
                                        + " issuerValid=true",
                                issuedDelta);
                throw new GoogleAuthenticationException(
                        "Không xác minh được chữ ký Google token. Vui lòng thử lại.");
            }
            return token.getPayload();
        } catch (BadCredentialsException e) {
            throw e;
        } catch (java.io.IOException | java.security.GeneralSecurityException e) {
            org.slf4j.LoggerFactory.getLogger(GoogleTokenVerifier.class)
                    .warn(
                            "Google token verification unavailable: {}",
                            e.getClass().getSimpleName());
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "Không thể kết nối Google để xác minh đăng nhập. Vui lòng thử lại.",
                    e);
        } catch (Exception e) {
            throw new GoogleAuthenticationException(
                    "Google ID Token không đúng định dạng. Vui lòng đăng nhập lại.");
        }
    }

    GoogleIdToken.Payload validate(GoogleIdToken.Payload p) {
        if (p.getIssuer() == null
                || !List.of("accounts.google.com", "https://accounts.google.com")
                        .contains(p.getIssuer()))
            throw new GoogleAuthenticationException("Google token có issuer không hợp lệ.");
        if (p.getAudience() == null || !p.getAudienceAsList().contains(clientId))
            throw new GoogleAuthenticationException(
                    "Google Client ID của frontend và backend không khớp (audience).");
        if (p.getExpirationTimeSeconds() == null
                || p.getExpirationTimeSeconds() <= System.currentTimeMillis() / 1000)
            throw new GoogleAuthenticationException(
                    "Phiên đăng nhập Google đã hết hạn. Vui lòng thử lại.");
        if (p.getSubject() == null || p.getSubject().isBlank())
            throw new GoogleAuthenticationException("Google token thiếu định danh tài khoản.");
        if (!Boolean.TRUE.equals(p.getEmailVerified()))
            throw new GoogleAuthenticationException("Email Google chưa được xác minh.");
        if (p.getEmail() == null || p.getEmail().isBlank() || p.getEmail().length() > 100)
            throw new GoogleAuthenticationException("Email Google không hợp lệ.");
        return p;
    }
}
