package com.sporthub.service;

import com.sporthub.constant.Permissions;
import com.sporthub.constant.Roles;
import com.sporthub.dto.request.UpdateRolePermissionsRequest;
import com.sporthub.dto.response.AdminPermissionResponse;
import com.sporthub.dto.response.AdminRoleResponse;
import com.sporthub.entity.Permission;
import com.sporthub.entity.Role;
import com.sporthub.entity.RolePermission;
import com.sporthub.entity.RolePermissionId;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.PermissionRepository;
import com.sporthub.repository.RolePermissionRepository;
import com.sporthub.repository.RoleRepository;
import com.sporthub.repository.UserRoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class AccessControlService {

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final UserRoleRepository userRoleRepository;

    // ==========================================
    // LẤY DANH SÁCH ROLE
    // ==========================================
    @Transactional(readOnly = true)
    public List<AdminRoleResponse> getRoles() {

        List<Role> roles = roleRepository.findAll();

        return roles.stream()
                .map(this::toRoleResponse)
                .toList();
    }

    // ==========================================
    // LẤY DANH SÁCH PERMISSION
    // ==========================================
    @Transactional(readOnly = true)
    public List<AdminPermissionResponse> getPermissions() {

        List<AdminPermissionResponse> result = new ArrayList<>();

        // Full declared catalog requires real provisioned rows; reads never create them.
        for (String code : Permissions.CATALOG) {

            Permission permission = permissionRepository
                    .findByCode(code)
                    .orElseThrow(() ->
                            new IllegalStateException(
                                    "Permission chưa được seed: " + code
                            )
                    );

            result.add(
                    new AdminPermissionResponse(
                            permission.getId(),
                            permission.getCode(),
                            Permissions.catalogDescription(permission.getCode(), permission.getDescription())
                    )
            );
        }

        return result;
    }

    // ==========================================
    // CẬP NHẬT PERMISSION CỦA ROLE
    // ==========================================
    @Transactional
    public AdminRoleResponse updateRolePermissions(
            Long roleId,
            UpdateRolePermissionsRequest request) {

        Role role = roleRepository.findById(roleId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy role có id = " + roleId
                        )
                );

        /*
         * ADMIN là role hệ thống tối cao.
         * Không cho sửa permission để tránh trường hợp
         * tự thu hồi quyền quản trị rồi khóa chính mình.
         */
        if (Roles.ADMIN.equals(role.getName())) {
            throw new IllegalArgumentException(
                    "Không thể thay đổi quyền của ADMIN"
            );
        }

        // Loại permission code bị trùng
        Set<String> uniqueCodes =
                new LinkedHashSet<>(request.getPermissionCodes());

        /*
         * Validate TOÀN BỘ permission trước khi xóa quyền cũ.
         * Nếu có code sai thì dừng luôn.
         */
        List<Permission> permissions = new ArrayList<>();

        for (String code : uniqueCodes) {

            if (!Permissions.CATALOG.contains(code)) {
                throw new IllegalArgumentException(
                        "Permission không hợp lệ: " + code
                );
            }

            Permission permission =
                    permissionRepository.findByCode(code)
                            .orElseThrow(() ->
                                    new ResourceNotFoundException(
                                            "Không tìm thấy permission: " + code
                                    )
                            );

            permissions.add(permission);
        }

        // Xóa toàn bộ permission hiện tại của role
        List<RolePermission> oldPermissions =
                rolePermissionRepository.findByRole_Id(roleId);

        Set<Long> requestedIds = permissions.stream().map(Permission::getId)
                .collect(java.util.stream.Collectors.toSet());
        Set<Long> existingIds = oldPermissions.stream().map(link -> link.getPermission().getId())
                .collect(java.util.stream.Collectors.toSet());
        rolePermissionRepository.deleteAll(oldPermissions.stream()
                .filter(link -> !requestedIds.contains(link.getPermission().getId())).toList());

        // Gán lại permission mới
        for (Permission permission : permissions) {
            if (existingIds.contains(permission.getId())) continue;

            RolePermission rolePermission =
                    new RolePermission();

            rolePermission.setId(
                    new RolePermissionId(
                            role.getId(),
                            permission.getId()
                    )
            );

            rolePermission.setRole(role);
            rolePermission.setPermission(permission);

            rolePermissionRepository.save(rolePermission);
        }

        return toRoleResponse(role);
    }

    // ==========================================
    // MAP ROLE -> RESPONSE
    // ==========================================
        private AdminRoleResponse toRoleResponse(Role role) {

        List<String> permissions;

        // Effective ADMIN authority; these codes do not assert persisted role_permission links.
        if (Roles.ADMIN.equals(role.getName())) {
                permissions = java.util.stream.Stream.concat(Permissions.ADMIN_EFFECTIVE.stream(),
                        rolePermissionRepository.findByRole_Id(role.getId()).stream()
                                .map(RolePermission::getPermission).map(Permission::getCode)
                                .filter(Permissions.VIEW_USER_SPORT_RANKS::equals)).distinct().toList();
        } else {
                permissions = rolePermissionRepository
                        .findByRole_Id(role.getId())
                        .stream()
                        .map(RolePermission::getPermission)
                        .map(Permission::getCode)
                        .toList();
        }

        long userCount =
                userRoleRepository.countByRole_Id(role.getId());

        return new AdminRoleResponse(
                role.getId(),
                role.getName(),
                userCount,
                permissions
        );
        }
}
