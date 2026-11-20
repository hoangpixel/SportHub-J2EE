package com.sporthub.security;

import java.util.Collection;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;

@Getter
public class CustomUserDetails extends User {
  private final Long id;
  private final String email;

  public CustomUserDetails(
      Long id,
      String username,
      String email,
      String password,
      boolean enabled,
      Collection<? extends GrantedAuthority> authorities) {
    super(username, password == null ? "" : password, enabled, true, true, true, authorities);
    this.id = id;
    this.email = email;
  }
}
