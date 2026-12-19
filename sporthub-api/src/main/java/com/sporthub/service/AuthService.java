package com.sporthub.service;

import com.sporthub.constant.Roles;
import com.sporthub.dto.request.LoginRequest;
import com.sporthub.dto.request.RegisterRequest;
import com.sporthub.dto.response.LoginResponse;
import com.sporthub.dto.response.RegisterResponse;
import com.sporthub.entity.Role;
import com.sporthub.entity.User;
import com.sporthub.entity.UserProfile;
import com.sporthub.entity.UserRole;
import com.sporthub.entity.UserRoleId;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.RoleRepository;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.UserRoleRepository;
import com.sporthub.security.JwtService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserRoleRepository userRoleRepository;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final AccountRankInitialization rankInitialization;

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public RegisterResponse register(RegisterRequest request) {
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new ConflictException("Username đã tồn tại");
        }

        if (userRepository.existsByEmail(request.getEmail())) {
            throw new ConflictException("Email đã tồn tại");
        }

        var rankScope = rankInitialization.prepare();
        User user = new User();
        user.setUsername(request.getUsername());
        user.setEmail(request.getEmail());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setStatus(UserStatus.ACTIVE);

        UserProfile profile = new UserProfile();
        profile.setFullName(request.getFullName());
        profile.setUser(user);
        user.setProfile(profile);

        user = userRepository.save(user);

        Role userRole =
                roleRepository
                        .findByName(Roles.USER)
                        .orElseThrow(() -> new RuntimeException("Không tìm thấy role USER"));

        UserRole userRoleEntity = new UserRole();
        userRoleEntity.setId(new UserRoleId(user.getId(), userRole.getId()));
        userRoleEntity.setUser(user);
        userRoleEntity.setRole(userRole);
        userRoleRepository.save(userRoleEntity);

        rankScope.initialize(user);
        return new RegisterResponse(
                user.getId(), user.getUsername(), user.getEmail(), user.getProfile().getFullName());
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        String identifier = request.getUsername().trim();
        String loginUsername =
                identifier.contains("@")
                        ? userRepository
                                .findByEmailIgnoreCase(identifier)
                                .map(User::getUsername)
                                .orElse(identifier)
                        : identifier;
        Authentication authentication =
                authenticationManager.authenticate(
                        new UsernamePasswordAuthenticationToken(
                                loginUsername, request.getPassword()));

        UserDetails userDetails = (UserDetails) authentication.getPrincipal();

        User user =
                userRepository
                        .findByUsername(userDetails.getUsername())
                        .orElseThrow(() -> new RuntimeException("Không tìm thấy user"));

        List<String> authorities =
                userDetails.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        List<String> roles = authorities.stream().filter(a -> a.startsWith("ROLE_")).toList();
        List<String> permissions =
                authorities.stream().filter(a -> !a.startsWith("ROLE_")).toList();

        String accessToken = jwtService.generateToken(userDetails, user.getId(), user.getEmail());

        return new LoginResponse(
                accessToken,
                "Bearer",
                user.getId(),
                userDetails.getUsername(),
                roles,
                permissions,
                user.getProfile() == null ? null : user.getProfile().getFullName(),
                user.getProfile() == null ? null : user.getProfile().getAvatarUrl());
    }

    public record RankInitializationResponse(List<Long> deferredSportIds) {}

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public RankInitializationResponse initializeMyRanks(String username) {
        var scope = rankInitialization.prepare();
        var user =
                userRepository
                        .findLockedByUsername(username)
                        .orElseThrow(
                                () ->
                                        new org.springframework.security.authentication
                                                .BadCredentialsException("AUTH_REQUIRED"));
        if (user.getStatus() != UserStatus.ACTIVE)
            throw new org.springframework.security.authentication.DisabledException(
                    "ACTIVE_ACCOUNT_REQUIRED");
        scope.initialize(user);
        return new RankInitializationResponse(scope.deferredSportIds());
    }
}
