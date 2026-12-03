package com.sporthub.controller;

import com.sporthub.dto.request.CreateAdminUserRequest;
import com.sporthub.dto.request.UpdateAdminUserRequest;
import com.sporthub.dto.request.UpdateUserRolesRequest;
import com.sporthub.dto.request.UpdateUserStatusRequest;
import com.sporthub.dto.response.UserResponse;
import com.sporthub.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

    private final UserService userService;

    // Lấy danh sách người dùng (tìm kiếm và phân trang)
    @GetMapping
    @PreAuthorize("hasRole('ADMIN') and hasAuthority(T(com.sporthub.constant.Permissions).VIEW_USERS)")
    public ResponseEntity<Page<UserResponse>> getUsers(
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) com.sporthub.enums.UserStatus status,
            @RequestParam(required = false) String role,
            @RequestParam(defaultValue = "id") String sortBy,
            @RequestParam(defaultValue = "desc") String direction) {
        return ResponseEntity.ok(userService.getUsers(keyword, page, size, status, role, sortBy, direction));
    }

    // Lấy chi tiết thông tin người dùng theo ID
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN') and hasAuthority(T(com.sporthub.constant.Permissions).VIEW_USERS)")
    public ResponseEntity<UserResponse> getUserById(@PathVariable Long id) {
        return ResponseEntity.ok(userService.getUserById(id));
    }

    // Cập nhật trạng thái tài khoản người dùng
    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_USER_STATUS)")
    public ResponseEntity<UserResponse> updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateUserStatusRequest request) {
        return ResponseEntity.ok(userService.updateStatus(id, request));
    }

    // Cập nhật danh sách vai trò (roles) của người dùng
    @PutMapping("/{id}/roles")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_USER_ROLES)")
    public ResponseEntity<UserResponse> updateRoles(
            @PathVariable Long id,
            @Valid @RequestBody UpdateUserRolesRequest request) {
        return ResponseEntity.ok(userService.updateRoles(id, request));
    }

    // Tạo mới tài khoản người dùng
    @PostMapping
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).CREATE_USER)")
    public ResponseEntity<UserResponse> createUser(@Valid @RequestBody CreateAdminUserRequest request) {
        return ResponseEntity.ok(userService.createUser(request));
    }

    // Cập nhật thông tin tài khoản người dùng
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_USER)")
    public ResponseEntity<UserResponse> updateUser(
            @PathVariable Long id,
            @Valid @RequestBody UpdateAdminUserRequest request) {
        return ResponseEntity.ok(userService.updateUser(id, request));
    }

    // Vô hiệu hóa (xóa mềm) tài khoản người dùng
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).DELETE_USER)")
    public ResponseEntity<Void> deleteUser(@PathVariable Long id) {
        userService.deactivateUser(id);
        return ResponseEntity.noContent().build();
    }

    // Cập nhật ảnh đại diện (avatar) của người dùng
    @PutMapping(value = "/{id}/avatar",consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_USER)")
    public ResponseEntity<UserResponse> updateAvatar(@PathVariable Long id, @RequestPart("file") MultipartFile file) {
        return ResponseEntity.ok(
                userService.updateUserAvatar(id, file)
        );
    }
}
