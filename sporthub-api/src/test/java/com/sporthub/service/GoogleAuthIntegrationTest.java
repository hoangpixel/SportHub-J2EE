package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.sporthub.dto.request.*;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import com.sporthub.security.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.*;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.*;

@DataJpaTest(
    properties = {
      "spring.jpa.hibernate.ddl-auto=create-drop",
      "spring.jpa.show-sql=false",
      "logging.level.root=WARN",
      "logging.level.org.hibernate.SQL=OFF",
      "logging.level.org.springframework=ERROR",
      "jwt.secret=c3BvcnRodWItdGVzdC1zaWduaW5nLWtleS0wMTIzNDU2Nzg5MDEyMzQ1Njc4OQ==",
      "jwt.expiration=600000"
    },
    showSql = false)
@Import({
  GoogleAuthService.class,
  AuthService.class,
  UserService.class,
  CustomUserDetailsService.class,
  JwtService.class,
  GoogleAuthIntegrationTest.Config.class
})
class GoogleAuthIntegrationTest {
  @TestConfiguration
  static class Config {
    @Bean
    PasswordEncoder encoder() {
      return new BCryptPasswordEncoder();
    }

    @Bean
    AuthenticationManager authenticationManager(
        CustomUserDetailsService users, PasswordEncoder encoder) {
      var p = new DaoAuthenticationProvider();
      p.setUserDetailsService(users);
      p.setPasswordEncoder(encoder);
      return new ProviderManager(p);
    }
  }

  @Autowired GoogleAuthService google;
  @Autowired AuthService auth;
  @Autowired UserService userService;
  @Autowired PasswordEncoder encoder;
  @MockBean AzureBlobStorageService storage;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired UserAuthProviderRepository providers;
  @Autowired JwtService jwt;
  @Autowired CustomUserDetailsService details;
  @MockBean GoogleTokenVerifier verifier;

  @BeforeEach
  void seed() {
    var role = new Role();
    role.setName("USER");
    roles.save(role);
  }

  GoogleIdToken.Payload claims(String email) {
    var c = new GoogleIdToken.Payload();
    c.setSubject("real-provider-subject-fixture");
    c.setEmail(email);
    c.setEmailVerified(true);
    c.set("name", "Google Test User");
    return c;
  }

  @Test
  void googleOnlySessionIsSporthubJwtAndPasswordLoginCannotBypass() {
    when(verifier.verify("token")).thenReturn(claims("google@example.invalid"));
    var login = google.login("token");
    assertEquals(login.getUsername(), jwt.extractUsername(login.getAccessToken()));
    assertEquals("Google Test User", login.getFullName());
    assertTrue(
        jwt.isTokenValid(login.getAccessToken(), details.loadUserByUsername(login.getUsername())));
    assertEquals(java.util.List.of("ROLE_USER"), login.getRoles());
    assertTrue(login.getPermissions().isEmpty());
    assertNull(users.findById(login.getUserId()).orElseThrow().getPasswordHash());
    var r = new LoginRequest();
    r.setUsername(login.getUsername());
    r.setPassword("anything");
    assertThrows(BadCredentialsException.class, () -> auth.login(r));
    var again = google.login("token");
    assertEquals(login.getUserId(), again.getUserId());
    assertEquals(1, providers.count());
  }

  @Test
  void legacyPasswordAccountOnlyLinksAfterPasswordConfirmation() {
    var r = new RegisterRequest();
    r.setUsername("legacyUser");
    r.setEmail("legacy@example.invalid");
    r.setFullName("Legacy User");
    r.setPassword("Password123!");
    auth.register(r);
    when(verifier.verify("token")).thenReturn(claims(r.getEmail()));
    assertThrows(ConflictException.class, () -> google.login("token"));
    google.link("legacyUser", "token", "Password123!");
    var g = google.login("token");
    var login = new LoginRequest();
    login.setUsername("legacyUser");
    login.setPassword("Password123!");
    assertEquals(g.getUserId(), auth.login(login).getUserId());
    assertEquals("Legacy User", auth.login(login).getFullName());
  }

  @Test
  void disabledAccountInvalidatesBothGoogleLoginAndIssuedJwt() {
    when(verifier.verify("token")).thenReturn(claims("locked@example.invalid"));
    var login = google.login("token");
    var u = users.findById(login.getUserId()).orElseThrow();
    u.setStatus(UserStatus.INACTIVE);
    users.saveAndFlush(u);
    assertThrows(DisabledException.class, () -> google.login("token"));
    assertFalse(
        jwt.isTokenValid(login.getAccessToken(), details.loadUserByUsername(login.getUsername())));
  }

  @Test
  void googleOnlyUserCanSetFirstPasswordThenMustConfirmOldPassword() {
    when(verifier.verify("token")).thenReturn(claims("firstpassword@example.invalid"));
    var googleLogin = google.login("token");
    String username = googleLogin.getUsername();
    assertFalse(userService.getCurrentUser(username).isHasPassword());
    var request = new ChangePasswordRequest();
    request.setNewPassword("FirstPassword123!");
    request.setConfirmPassword("FirstPassword123!");
    userService.changePassword(username, request);
    var hash = users.findById(googleLogin.getUserId()).orElseThrow().getPasswordHash();
    assertNotEquals(request.getNewPassword(), hash);
    assertTrue(encoder.matches(request.getNewPassword(), hash));
    assertTrue(userService.getCurrentUser(username).isHasPassword());
    var passwordLogin = new LoginRequest();
    passwordLogin.setUsername(username);
    passwordLogin.setPassword(request.getNewPassword());
    assertEquals(googleLogin.getUserId(), auth.login(passwordLogin).getUserId());
    assertEquals(googleLogin.getUserId(), google.login("token").getUserId());
    request.setNewPassword("SecondPassword123!");
    request.setConfirmPassword("SecondPassword123!");
    assertThrows(
        IllegalArgumentException.class, () -> userService.changePassword(username, request));
    request.setOldPassword("incorrect-password");
    assertThrows(
        IllegalArgumentException.class, () -> userService.changePassword(username, request));
    request.setOldPassword("FirstPassword123!");
    userService.changePassword(username, request);
    passwordLogin.setPassword(request.getNewPassword());
    assertEquals(googleLogin.getUserId(), auth.login(passwordLogin).getUserId());
  }
}
