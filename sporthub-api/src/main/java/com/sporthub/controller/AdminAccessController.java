package com.sporthub.controller;

import com.sporthub.dto.request.UpdateRolePermissionsRequest;
import com.sporthub.dto.response.AdminPermissionResponse;
import com.sporthub.dto.response.AdminRoleResponse;
import com.sporthub.service.AccessControlService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/access")
@RequiredArgsConstructor
public class AdminAccessController {

    private final AccessControlService accessControlService;

    // Lấy danh sách vai trò (roles)
    @GetMapping("/roles")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_ROLES)")
    public ResponseEntity<List<AdminRoleResponse>> getRoles() {
        return ResponseEntity.ok(accessControlService.getRoles());
    }

    // Lấy danh sách quyền hạn (permissions)
    @GetMapping("/permissions")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_PERMISSIONS)")
    public ResponseEntity<List<AdminPermissionResponse>> getPermissions() {
        return ResponseEntity.ok(accessControlService.getPermissions());
    }

    // Cập nhật danh sách quyền hạn cho vai trò
    @PutMapping("/roles/{roleId}/permissions")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_ROLE_PERMISSIONS)")
    public ResponseEntity<AdminRoleResponse> updateRolePermissions(
            @PathVariable Long roleId,
            @Valid @RequestBody UpdateRolePermissionsRequest request) {
        return ResponseEntity.ok(accessControlService.updateRolePermissions(roleId, request));
    }
}