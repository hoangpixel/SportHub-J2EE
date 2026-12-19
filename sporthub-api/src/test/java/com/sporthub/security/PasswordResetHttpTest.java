package com.sporthub.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.sporthub.config.SecurityConfig;
import com.sporthub.controller.PasswordResetController;
import com.sporthub.service.password.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.*;

@WebMvcTest(
        controllers = PasswordResetController.class,
        properties = {
            "jwt.secret=c3BvcnRodWItdGVzdC1zaWduaW5nLWtleS0wMTIzNDU2Nzg5MDEyMzQ1Njc4OQ==",
            "jwt.expiration=600000"
        })
@Import({
    SecurityConfig.class,
    JwtAuthenticationFilter.class,
    JwtService.class,
    PasswordResetHttpTest.Probe.class
})
class PasswordResetHttpTest {
    @RestController
    static class Probe {
        @GetMapping("/api/private-probe")
        String protectedResource() {
            return "ok";
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockBean PasswordResetService reset;
    @MockBean CustomUserDetailsService users;
    @MockBean PasswordEncoder encoder;

    @Test
    void anonymousRequestIsGenericNoStoreAndNeverTrustsForwardedFor() throws Exception {
        when(reset.request(anyString(), anyString()))
                .thenReturn(
                        new PasswordResetService.RequestResult(
                                PasswordResetService.GENERIC,
                                300,
                                60,
                                "00000000-0000-0000-0000-000000000000"));
        mvc.perform(
                        post("/api/auth/password-reset/request")
                                .with(
                                        r -> {
                                            r.setRemoteAddr("192.0.2.9");
                                            return r;
                                        })
                                .header("X-Forwarded-For", "198.51.100.4")
                                .contentType("application/json")
                                .content("{\"email\":\"person@example.invalid\"}"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("message").value(PasswordResetService.GENERIC));
        verify(reset).request("person@example.invalid", "192.0.2.9");
    }

    @Test
    void verifyAndResetAreAnonymousButOnlyExactPostPathsArePublic() throws Exception {
        when(reset.verify(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new PasswordResetService.Grant("A".repeat(43), 300));
        mvc.perform(
                        post("/api/auth/password-reset/verify")
                                .contentType("application/json")
                                .content(
                                        "{\"email\":\"p@example.invalid\",\"challengeId\":\"00000000-0000-0000-0000-000000000000\",\"otp\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("resetToken").exists())
                .andExpect(jsonPath("accessToken").doesNotExist());
        mvc.perform(
                        post("/api/auth/password-reset/reset")
                                .contentType("application/json")
                                .content(
                                        "{\"email\":\"p@example.invalid\",\"resetToken\":\""
                                                + "A".repeat(43)
                                                + "\",\"newPassword\":\"new-password\",\"confirmPassword\":\"new-password\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("accessToken").doesNotExist());
        for (String path :
                List.of(
                        "/api/auth/password-reset/request",
                        "/api/auth/password-reset/verify",
                        "/api/auth/password-reset/reset"))
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/password-reset/admin")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/google/link")).andExpect(status().isUnauthorized());
    }

    @Test
    void invalidDtoAndRateLimitAreSafeResponses() throws Exception {
        mvc.perform(
                        post("/api/auth/password-reset/verify")
                                .contentType("application/json")
                                .content("{\"email\":\"invalid\",\"otp\":\"bad\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"));
        verifyNoInteractions(reset);
        when(reset.verify(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new PasswordResetFault(429));
        mvc.perform(
                        post("/api/auth/password-reset/verify")
                                .contentType("application/json")
                                .content(
                                        "{\"email\":\"p@example.invalid\",\"challengeId\":\"00000000-0000-0000-0000-000000000000\",\"otp\":\"123456\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void malformedJsonAndInvalidPasswordsAreGenericNoStoreWithoutCallingService() throws Exception {
        mvc.perform(
                        post("/api/auth/password-reset/reset")
                                .contentType("application/json")
                                .content("{\"newPassword\":\"private-incomplete-value\""))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(
                        content()
                                .string(
                                        org.hamcrest.Matchers.not(
                                                org.hamcrest.Matchers.containsString(
                                                        "private-incomplete-value"))));
        mvc.perform(
                        post("/api/auth/password-reset/reset")
                                .contentType("application/json")
                                .content(
                                        "{\"email\":\"p@example.invalid\",\"resetToken\":\""
                                                + "A".repeat(43)
                                                + "\",\"newPassword\":\"short\",\"confirmPassword\":\"short\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("message").value(new PasswordResetFault(400).getMessage()));
        verifyNoInteractions(reset);
    }

    @Test
    void unavailableResetServiceDoesNotLeakConfiguration() throws Exception {
        when(reset.request(anyString(), anyString())).thenThrow(new PasswordResetFault(503));
        mvc.perform(
                        post("/api/auth/password-reset/request")
                                .contentType("application/json")
                                .content("{\"email\":\"p@example.invalid\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("message").value(new PasswordResetFault(503).getMessage()));
    }

    @Test
    void realJwtVersionIsCheckedByAuthenticatedHttpFilter() throws Exception {
        var issued =
                new CustomUserDetails(1L, "person", "p@example.invalid", "", true, List.of(), 0);
        String old = jwt.generateToken(issued, 1L, "p@example.invalid");
        var current =
                new CustomUserDetails(1L, "person", "p@example.invalid", "", true, List.of(), 1);
        when(users.loadUserByUsername("person")).thenReturn(current);
        mvc.perform(get("/api/private-probe").header("Authorization", "Bearer " + old))
                .andExpect(status().isUnauthorized());
        mvc.perform(
                        get("/api/private-probe")
                                .header(
                                        "Authorization",
                                        "Bearer "
                                                + jwt.generateToken(
                                                        current, 1L, "p@example.invalid")))
                .andExpect(status().isOk());
    }
}
