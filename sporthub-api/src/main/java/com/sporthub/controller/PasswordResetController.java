package com.sporthub.controller;

import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.service.password.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth/password-reset")
public class PasswordResetController {
    private final PasswordResetService service;

    public PasswordResetController(PasswordResetService service) {
        this.service = service;
    }

    public static class EmailInput {
        @NotBlank
        @Email
        @Size(max = 100)
        public String email;
    }

    public static class VerifyInput extends EmailInput {
        @NotBlank
        @Pattern(regexp = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        public String challengeId;

        @NotBlank
        @Pattern(regexp = "[0-9]{6}")
        public String otp;
    }

    public static class ResetInput extends EmailInput {
        @NotBlank
        @Pattern(regexp = "[A-Za-z0-9_-]{43}")
        public String resetToken;

        @NotBlank
        @Size(min = 8, max = 72)
        public String newPassword;

        @NotBlank
        @Size(min = 8, max = 72)
        public String confirmPassword;
    }

    @PostMapping("/request")
    public ResponseEntity<?> request(
            @Valid @RequestBody EmailInput input, HttpServletRequest request) {
        return ResponseEntity.accepted()
                .cacheControl(CacheControl.noStore())
                .body(service.request(input.email, request.getRemoteAddr()));
    }

    @PostMapping("/verify")
    public ResponseEntity<?> verify(
            @Valid @RequestBody VerifyInput input, HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        service.verify(
                                input.email,
                                input.challengeId,
                                input.otp,
                                request.getRemoteAddr()));
    }

    @PostMapping("/reset")
    public ResponseEntity<?> reset(
            @Valid @RequestBody ResetInput input, HttpServletRequest request) {
        service.reset(
                input.email,
                input.resetToken,
                input.newPassword,
                input.confirmPassword,
                request.getRemoteAddr());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        java.util.Map.of(
                                "message", "Đặt lại mật khẩu thành công. Vui lòng đăng nhập lại."));
    }

    @ExceptionHandler(PasswordResetFault.class)
    public ResponseEntity<?> failure(PasswordResetFault error) {
        return ResponseEntity.status(error.getStatus())
                .cacheControl(CacheControl.noStore())
                .body(new ErrorResponse(error.getStatus(), error.getMessage()));
    }

    @ExceptionHandler({
        org.springframework.web.bind.MethodArgumentNotValidException.class,
        org.springframework.http.converter.HttpMessageNotReadableException.class
    })
    public ResponseEntity<?> invalidInput(Exception ignored) {
        return failure(new PasswordResetFault(400));
    }
}
