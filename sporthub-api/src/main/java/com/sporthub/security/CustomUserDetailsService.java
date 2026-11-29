package com.sporthub.security;

import com.sporthub.constant.Permissions;
import com.sporthub.constant.Roles;
import com.sporthub.entity.Permission;
import com.sporthub.entity.User;
import com.sporthub.entity.UserRole;
import com.sporthub.enums.UserStatus;
import com.sporthub.repository.PermissionRepository;
import com.sporthub.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;
    private final PermissionRepository permissionRepository;

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {

        User user = userRepository.findWithRolesByUsername(username)
                .orElseThrow(() ->
                        new UsernameNotFoundException(
                                "Không tìm thấy user: " + username
                        )
                );

        Set<GrantedAuthority> authorities = new LinkedHashSet<>();

        boolean isAdmin = false;

        // ==========================================
        // ROLE
        // ==========================================
        for (UserRole userRole : user.getUserRoles()) {

            String roleName = userRole.getRole().getName();

            authorities.add(
                    new SimpleGrantedAuthority(
                            "ROLE_" + roleName
                    )
            );

            if (Roles.ADMIN.equals(roleName) && user.getId() != null && user.getId() > 0
                    && user.getStatus() == UserStatus.ACTIVE) {
                isAdmin = true;
            }
        }

        // ==========================================
        // PERMISSION
        // ==========================================
        if (isAdmin) {

            // Effective authority from the freshly loaded persisted ADMIN role, not DB assignments.
            for (String permissionCode : Permissions.ADMIN_EFFECTIVE) {
                authorities.add(new SimpleGrantedAuthority(permissionCode));
            }

        }

        // Never synthesize the new Rank read grant from ADMIN identity.
        for (Permission permission : permissionRepository.findPermissionsByUsername(username)) {
            if (!isAdmin || Permissions.VIEW_USER_SPORT_RANKS.equals(permission.getCode())) {
                authorities.add(new SimpleGrantedAuthority(permission.getCode()));
            }
        }

        return new CustomUserDetails(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getPasswordHash(),
                user.getStatus() == UserStatus.ACTIVE,
                authorities,
                user.getCredentialVersion()
        );
    }
}
