package com.sporthub.service;

import com.sporthub.dto.request.ChangePasswordRequest;
import com.sporthub.dto.request.CreateAdminUserRequest;
import com.sporthub.dto.request.UpdateAdminUserRequest;
import com.sporthub.dto.request.UpdateProfileRequest;
import com.sporthub.dto.request.UpdateUserRolesRequest;
import com.sporthub.dto.request.UpdateUserStatusRequest;
import com.sporthub.dto.response.UserResponse;
import com.sporthub.entity.Role;
import com.sporthub.entity.User;
import com.sporthub.entity.UserProfile;
import com.sporthub.entity.UserRole;
import com.sporthub.entity.UserRoleId;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.PermissionRepository;
import com.sporthub.repository.RoleRepository;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.UserRoleRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserRoleRepository userRoleRepository;
    private final PasswordEncoder passwordEncoder;
    private final PermissionRepository permissionRepository;
    private final AzureBlobStorageService azureBlobStorageService;
    private final jakarta.persistence.EntityManager entityManager;
    private final AccountRankInitialization rankInitialization;

    @Transactional(readOnly = true)
    public Page<UserResponse> getUsers(String keyword, int page, int size) {
        return getUsers(keyword, page, size, null, null, "id", "desc");
    }

    @Transactional(readOnly = true)
    public Page<UserResponse> getUsers(
            String keyword,
            int page,
            int size,
            UserStatus status,
            String role,
            String sortBy,
            String direction) {
        if (!java.util.Set.of("id", "username", "email", "status").contains(sortBy))
            throw new IllegalArgumentException("Unsupported user sort field");
        if (!java.util.Set.of("asc", "desc").contains(direction))
            throw new IllegalArgumentException("Invalid sort direction");
        Sort sort = Sort.by(Sort.Direction.fromString(direction), sortBy);
        if (!"id".equals(sortBy)) sort = sort.and(Sort.by("id"));
        Pageable pageable =
                PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)), sort);
        org.springframework.data.jpa.domain.Specification<User> spec =
                (root, query, cb) -> {
                    var predicates =
                            new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
                    if (keyword != null && !keyword.isBlank()) {
                        String pattern =
                                "%"
                                        + keyword.trim()
                                                .toLowerCase(java.util.Locale.ROOT)
                                                .replace("!", "!!")
                                                .replace("%", "!%")
                                                .replace("_", "!_")
                                        + "%";
                        predicates.add(
                                cb.or(
                                        cb.like(cb.lower(root.get("username")), pattern, '!'),
                                        cb.like(cb.lower(root.get("email")), pattern, '!')));
                    }
                    if (status != null) predicates.add(cb.equal(root.get("status"), status));
                    if (role != null && !role.isBlank()) {
                        query.distinct(true);
                        predicates.add(
                                cb.equal(root.join("userRoles").get("role").get("name"), role));
                    }
                    return cb.and(
                            predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
                };
        return userRepository.findAll(spec, pageable).map(this::toUserResponse);
    }

    @Transactional(readOnly = true)
    public UserResponse getUserById(Long id) {
        User user =
                userRepository
                        .findById(id)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy user có id = " + id));

        return toUserResponse(user);
    }

    @Transactional
    public UserResponse updateStatus(Long id, UpdateUserStatusRequest request) {
        User user =
                userRepository
                        .findById(id)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy user có id = " + id));

        user.setStatus(request.getStatus());
        userRepository.save(user);

        return toUserResponse(user);
    }

    private UserResponse toUserResponse(User user) {
        List<String> roles =
                user.getUserRoles().stream().map(UserRole::getRole).map(Role::getName).toList();

        List<String> permissions =
                permissionRepository.findPermissionsByUsername(user.getUsername()).stream()
                        .map(permission -> permission.getCode())
                        .toList();

        UserProfile profile = user.getProfile();

        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                profile != null ? profile.getFullName() : null,
                profile != null ? profile.getPhone() : null,
                profile != null ? profile.getGender() : null,
                profile != null ? profile.getDateOfBirth() : null,
                profile != null ? profile.getAvatarUrl() : null,
                profile != null ? profile.getAddress() : null,
                profile != null ? profile.getCity() : null,
                user.getStatus(),
                roles,
                permissions,
                user.getPasswordHash() != null);
    }

    @Transactional
    public UserResponse updateRoles(Long id, UpdateUserRolesRequest request) {
        User user =
                userRepository
                        .findLockedById(id)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy user có id = " + id));

        List<Role> roles =
                request.getRoles().stream()
                        .map(
                                roleName ->
                                        roleRepository
                                                .findByName(roleName)
                                                .orElseThrow(
                                                        () ->
                                                                new IllegalArgumentException(
                                                                        "Role không tồn tại: "
                                                                                + roleName)))
                        .toList();

        java.util.Set<Long> requestedIds =
                roles.stream().map(Role::getId).collect(java.util.stream.Collectors.toSet());
        user.getUserRoles().removeIf(link -> !requestedIds.contains(link.getRole().getId()));
        java.util.Set<Long> existingIds =
                user.getUserRoles().stream()
                        .map(link -> link.getRole().getId())
                        .collect(java.util.stream.Collectors.toSet());
        for (Role role : roles) {
            if (existingIds.contains(role.getId())) continue;
            UserRole userRole = new UserRole();
            userRole.setId(new UserRoleId(user.getId(), role.getId()));
            userRole.setUser(user);
            userRole.setRole(role);
            user.getUserRoles().add(userRole);
        }

        User updatedUser =
                userRepository
                        .findWithRolesById(id)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy user có id = " + id));

        return toUserResponse(updatedUser);
    }

    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(String username) {
        User user =
                userRepository
                        .findWithRolesByUsername(username)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy user"));

        return toUserResponse(user);
    }

    @Transactional
    public UserResponse updateProfile(String username, UpdateProfileRequest request) {
        User user =
                userRepository
                        .findWithRolesByUsername(username)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy user"));

        UserProfile profile = user.getProfile();
        if (profile == null) {
            profile = new UserProfile();
            profile.setUser(user);
            user.setProfile(profile);
        }

        profile.setFullName(request.getFullName());
        profile.setPhone(request.getPhone());
        profile.setGender(request.getGender());
        profile.setDateOfBirth(request.getDateOfBirth());
        profile.setAddress(request.getAddress());
        profile.setCity(request.getCity());

        if (request.getAvatarUrl() != null && !request.getAvatarUrl().isBlank()) {
            profile.setAvatarUrl(request.getAvatarUrl());
        }

        userRepository.save(user);
        return toUserResponse(user);
    }

    @Transactional
    public void changePassword(String username, ChangePasswordRequest request) {
        User user =
                userRepository
                        .findLockedByUsername(username)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy user"));

        entityManager.refresh(user, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);

        boolean hasPassword = user.getPasswordHash() != null;
        if (hasPassword) {
            if (request.getOldPassword() == null || request.getOldPassword().isBlank()) {
                throw new IllegalArgumentException("Vui lòng nhập mật khẩu hiện tại");
            }
            if (!passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash())) {
                throw new IllegalArgumentException("Mật khẩu cũ không chính xác");
            }
        }

        if (request.getNewPassword() == null
                || request.getNewPassword().isBlank()
                || request.getNewPassword().length() < 8) {
            throw new IllegalArgumentException("Mật khẩu mới phải có ít nhất 8 ký tự");
        }

        if (!request.getNewPassword().equals(request.getConfirmPassword())) {
            throw new IllegalArgumentException("Xác nhận mật khẩu không khớp");
        }

        if (hasPassword
                && passwordEncoder.matches(request.getNewPassword(), user.getPasswordHash())) {
            throw new IllegalArgumentException("Mật khẩu mới không được trùng mật khẩu cũ");
        }

        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        user.setCredentialVersion(Math.addExact(user.getCredentialVersion(), 1));
        userRepository.save(user);
    }

    @Transactional
    public UserResponse updateAvatar(String username, MultipartFile file) {
        User user =
                userRepository
                        .findByUsername(username)
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy người dùng"));

        String imageUrl = azureBlobStorageService.uploadImage(file, "avatars");

        UserProfile profile = user.getProfile();
        if (profile == null) {
            profile = new UserProfile();
            profile.setUser(user);
            user.setProfile(profile);
        }

        profile.setAvatarUrl(imageUrl);
        userRepository.save(user);

        return toUserResponse(user);
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public UserResponse createUser(CreateAdminUserRequest request) {
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new ConflictException("Username đã tồn tại: " + request.getUsername());
        }

        if (userRepository.existsByEmail(request.getEmail())) {
            throw new ConflictException("Email đã tồn tại: " + request.getEmail());
        }

        List<Role> roles =
                request.getRoles().stream()
                        .map(
                                roleName ->
                                        roleRepository
                                                .findByName(roleName)
                                                .orElseThrow(
                                                        () ->
                                                                new IllegalArgumentException(
                                                                        "Role không tồn tại: "
                                                                                + roleName)))
                        .toList();

        var rankScope = rankInitialization.prepare();
        User user = new User();
        user.setUsername(request.getUsername());
        user.setEmail(request.getEmail());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setStatus(request.getStatus() != null ? request.getStatus() : UserStatus.ACTIVE);

        UserProfile profile = new UserProfile();
        profile.setUser(user);
        profile.setFullName(request.getFullName());
        profile.setPhone(request.getPhone());
        profile.setGender(request.getGender());
        profile.setDateOfBirth(request.getDateOfBirth());
        profile.setAddress(request.getAddress());
        profile.setCity(request.getCity());
        user.setProfile(profile);

        user = userRepository.save(user);

        for (Role role : roles) {
            UserRole userRole = new UserRole();
            userRole.setId(new UserRoleId(user.getId(), role.getId()));
            userRole.setUser(user);
            userRole.setRole(role);
            UserRole savedRole = userRoleRepository.save(userRole);
            user.getUserRoles().add(savedRole);
        }

        rankScope.initialize(user);
        User createdUser =
                userRepository
                        .findWithRolesById(user.getId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy user vừa tạo"));

        return toUserResponse(createdUser);
    }

    @Transactional
    public UserResponse updateUser(Long id, UpdateAdminUserRequest request) {
        User user =
                userRepository
                        .findWithRolesById(id)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy user có id = " + id));

        if (request.getUsername() != null && !request.getUsername().equals(user.getUsername())) {
            if (userRepository.existsByUsername(request.getUsername())) {
                throw new ConflictException("Username đã tồn tại: " + request.getUsername());
            }
            user.setUsername(request.getUsername());
        }

        if (request.getEmail() != null && !request.getEmail().equalsIgnoreCase(user.getEmail())) {
            if (userRepository.existsByEmail(request.getEmail())) {
                throw new ConflictException("Email đã tồn tại: " + request.getEmail());
            }
            user.setEmail(request.getEmail());
        }

        UserProfile profile = user.getProfile();
        if (profile == null) {
            profile = new UserProfile();
            profile.setUser(user);
            user.setProfile(profile);
        }

        profile.setFullName(request.getFullName());
        profile.setPhone(request.getPhone());
        profile.setGender(request.getGender());
        profile.setDateOfBirth(request.getDateOfBirth());
        profile.setAddress(request.getAddress());
        profile.setCity(request.getCity());

        userRepository.save(user);
        return toUserResponse(user);
    }

    @Transactional
    public void deactivateUser(Long id) {
        User user =
                userRepository
                        .findById(id)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy user có id = " + id));

        user.setStatus(UserStatus.INACTIVE);
        userRepository.save(user);
    }

    @Transactional
    public UserResponse updateUserAvatar(Long id, MultipartFile file) {

        User user =
                userRepository
                        .findWithRolesById(id)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy user có id = " + id));

        String imageUrl = azureBlobStorageService.uploadImage(file, "avatars");

        UserProfile profile = user.getProfile();

        if (profile == null) {
            profile = new UserProfile();
            profile.setUser(user);
            user.setProfile(profile);
        }

        profile.setAvatarUrl(imageUrl);

        userRepository.save(user);

        return toUserResponse(user);
    }
}
