package com.sporthub.controller;

import com.sporthub.dto.request.*;
import com.sporthub.dto.response.LoginResponse;
import com.sporthub.service.GoogleAuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth/google")
@RequiredArgsConstructor
public class GoogleAuthController {
    private final GoogleAuthService service;

    @PostMapping
    public LoginResponse login(@Valid @RequestBody GoogleLoginRequest r) {
        return service.login(r.idToken());
    }

    @PostMapping("/link")
    public ResponseEntity<Void> link(Authentication auth, @Valid @RequestBody GoogleLinkRequest r) {
        service.link(auth.getName(), r.idToken(), r.currentPassword());
        return ResponseEntity.noContent().build();
    }
}
