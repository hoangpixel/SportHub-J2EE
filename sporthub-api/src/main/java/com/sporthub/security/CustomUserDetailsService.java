package com.sporthub.security;

import com.sporthub.entity.Permission;
import com.sporthub.entity.User;
import com.sporthub.entity.UserRole;
import com.sporthub.repository.PermissionRepository;
import com.sporthub.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService
        implements UserDetailsService {

    private final UserRepository userRepository;
    private final PermissionRepository permissionRepository;

    @Override
    public UserDetails loadUserByUsername(String username)
            throws UsernameNotFoundException {

        User user = userRepository
                .findWithRolesByUsername(username)
                .orElseThrow(() ->
                        new UsernameNotFoundException(
                                "Không tìm thấy user: " + username
                        )
                );

        List<SimpleGrantedAuthority> authorities =
                new ArrayList<>();

        // =========================
        // ROLE
        // =========================
        user.getUserRoles()
                .stream()
                .map(UserRole::getRole)
                .forEach(role ->
                        authorities.add(
                                new SimpleGrantedAuthority(
                                        "ROLE_" + role.getName()
                                )
                        )
                );

        // =========================
        // PERMISSION
        // =========================
        List<Permission> permissions =
                permissionRepository
                        .findPermissionsByUsername(username);

        permissions.forEach(permission ->
                authorities.add(
                        new SimpleGrantedAuthority(
                                permission.getCode()
                        )
                )
        );

        return org.springframework.security.core.userdetails.User
                .withUsername(user.getUsername())
                .password(user.getPasswordHash())
                .authorities(authorities)
                .build();
    }
}