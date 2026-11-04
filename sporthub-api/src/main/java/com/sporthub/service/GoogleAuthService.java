package com.sporthub.service;

import com.sporthub.constant.Roles;
import com.sporthub.dto.response.LoginResponse;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import com.sporthub.security.*;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.*;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class GoogleAuthService {
  private final GoogleTokenVerifier verifier;
  private final UserAuthProviderRepository providers;
  private final UserRepository users;
  private final RoleRepository roles;
  private final UserRoleRepository userRoles;
  private final CustomUserDetailsService detailsService;
  private final JwtService jwt;
  private final PasswordEncoder encoder;

  @Transactional
  public LoginResponse login(String idToken) {
    var claims = verifier.verify(idToken);
    var identity = providers.findByProviderAndProviderSubject("GOOGLE", claims.getSubject());
    User user;
    if (identity.isPresent()) user = identity.get().getUser();
    else {
      if (users.findByEmailIgnoreCase(claims.getEmail()).isPresent())
        throw new ConflictException("Email đã có tài khoản. Hãy đăng nhập bằng tài khoản hiện có.");
      user = new User();
      user.setEmail(claims.getEmail());
      String username;
      do {
        username = "google" + UUID.randomUUID().toString().replace("-", "");
      } while (users.existsByUsername(username));
      user.setUsername(username);
      user.setStatus(UserStatus.ACTIVE);
      var profile = new UserProfile();
      profile.setUser(user);
      profile.setFullName(limit((String) claims.get("name"), 100));
      profile.setAvatarUrl(limit((String) claims.get("picture"), 255));
      user.setProfile(profile);
      user = users.save(user);
      Role role =
          roles
              .findByName(Roles.USER)
              .orElseThrow(() -> new IllegalStateException("Thiếu role USER"));
      var ur = new UserRole();
      ur.setId(new UserRoleId(user.getId(), role.getId()));
      ur.setUser(user);
      ur.setRole(role);
      UserRole savedRole = userRoles.saveAndFlush(ur);
      user.getUserRoles().add(savedRole);
      linkIdentity(user, claims.getSubject());
    }
    if (user.getStatus() != UserStatus.ACTIVE) throw new DisabledException("Tài khoản đã bị khóa");
    var details = detailsService.loadUserByUsername(user.getUsername());
    var authorities =
        details.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    return new LoginResponse(
        jwt.generateToken(details, user.getId(), user.getEmail()),
        "Bearer",
        user.getId(),
        user.getUsername(),
        authorities.stream().filter(a -> a.startsWith("ROLE_")).toList(),
        authorities.stream().filter(a -> !a.startsWith("ROLE_")).toList(),
        user.getProfile() == null ? null : user.getProfile().getFullName());
  }

  @Transactional
  public void link(String username, String idToken, String password) {
    User user =
        users
            .findByUsername(username)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản"));
    if (user.getStatus() != UserStatus.ACTIVE) throw new DisabledException("Tài khoản đã bị khóa");
    if (user.getPasswordHash() == null || !encoder.matches(password, user.getPasswordHash()))
      throw new ForbiddenException("Mật khẩu xác nhận không đúng");
    var claims = verifier.verify(idToken);
    var identity = providers.findByProviderAndProviderSubject("GOOGLE", claims.getSubject());
    if (identity.isPresent()) {
      if (!identity.get().getUser().getId().equals(user.getId()))
        throw new ConflictException("Google đã liên kết tài khoản khác");
      return;
    }
    if (providers.findByUser_IdAndProvider(user.getId(), "GOOGLE").isPresent())
      throw new ConflictException("Tài khoản đã liên kết một Google khác");
    linkIdentity(user, claims.getSubject());
  }

  private void linkIdentity(User user, String subject) {
    var p = new UserAuthProvider();
    p.setUser(user);
    p.setProvider("GOOGLE");
    p.setProviderSubject(subject);
    providers.saveAndFlush(p);
  }

  private String limit(String s, int n) {
    return s == null ? null : s.substring(0, Math.min(s.length(), n));
  }
}
