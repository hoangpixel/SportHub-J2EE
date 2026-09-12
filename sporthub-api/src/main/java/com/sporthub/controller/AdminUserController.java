package com.sporthub.controller;

import com.sporthub.constant.Permissions;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    @GetMapping
    @PreAuthorize(
            "hasAuthority(T(com.sporthub.constant.Permissions).VIEW_USERS)"
    )
    public ResponseEntity<Map<String, String>> getUsers() {

        return ResponseEntity.ok(
                Map.of(
                        "message",
                        "Bạn có quyền xem danh sách User"
                )
        );
    }
}