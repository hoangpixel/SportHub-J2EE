package com.sporthub.service;

import com.sporthub.constant.Roles;
import com.sporthub.dto.request.LoginRequest;
import com.sporthub.dto.request.RegisterRequest;
import com.sporthub.dto.response.LoginResponse;
import com.sporthub.dto.response.RegisterResponse;
import com.sporthub.entity.Role;
import com.sporthub.entity.User;
import com.sporthub.entity.UserRole;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.RoleRepository;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.UserRoleRepository;
import com.sporthub.security.JwtService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {
    @Test
    void registrationPersistsExplicitUsernameAndSeparateProfileName() {
        var request = createRegisterRequest();
        request.setUsername("test01");
        request.setEmail("123@example.invalid");
        request.setFullName("Separate Profile Name");
        when(userRepository.save(any()))
                .thenAnswer(
                        c -> {
                            User u = c.getArgument(0);
                            u.setId(9L);
                            return u;
                        });
        var role = new Role();
        role.setId(1L);
        role.setName(Roles.USER);
        when(roleRepository.findByName(Roles.USER)).thenReturn(Optional.of(role));
        var response = authService.register(request);
        assertEquals("test01", response.getUsername());
        assertEquals("Separate Profile Name", response.getFullName());
        var saved = org.mockito.ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertEquals("test01", saved.getValue().getUsername());
        assertEquals("Separate Profile Name", saved.getValue().getProfile().getFullName());
        verify(rankScope).initialize(saved.getValue());
    }

    @Test
    void explicitCatchupUsesAuthenticatedLockedAccountAndReturnsDeferredSports() throws Exception {
        var user = new User();
        user.setId(7L);
        user.setStatus(com.sporthub.enums.UserStatus.ACTIVE);
        when(userRepository.findLockedByUsername("current")).thenReturn(Optional.of(user));
        when(rankScope.deferredSportIds()).thenReturn(List.of(6L));
        assertEquals(List.of(6L), authService.initializeMyRanks("current").deferredSportIds());
        verify(rankScope).initialize(user);
        verify(userRepository, never()).save(any());
        var method =
                com.sporthub.controller.AuthController.class.getMethod(
                        "initializeRanks", Authentication.class);
        assertEquals(
                "isAuthenticated()",
                method.getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class)
                        .value());
    }

    @Mock private UserRepository userRepository;

    @Mock private RoleRepository roleRepository;

    @Mock private UserRoleRepository userRoleRepository;

    @Mock private AuthenticationManager authenticationManager;

    @Mock private JwtService jwtService;

    @Mock private PasswordEncoder passwordEncoder;

    @Mock private AccountRankInitialization rankInitialization;
    @Mock private AccountRankInitialization.Prepared rankScope;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService =
                new AuthService(
                        userRepository,
                        roleRepository,
                        userRoleRepository,
                        authenticationManager,
                        jwtService,
                        passwordEncoder,
                        rankInitialization);
        lenient().when(rankInitialization.prepare()).thenReturn(rankScope);
    }

    @Test
    void register_success() {
        RegisterRequest request = createRegisterRequest();

        when(userRepository.existsByUsername(request.getUsername())).thenReturn(false);
        when(userRepository.existsByEmail(request.getEmail())).thenReturn(false);
        when(passwordEncoder.encode(request.getPassword())).thenReturn("hashed-password");

        when(userRepository.save(any(User.class)))
                .thenAnswer(
                        invocation -> {
                            User user = invocation.getArgument(0);
                            user.setId(1L);
                            return user;
                        });

        Role role = new Role();
        role.setId(1L);
        role.setName(Roles.USER);

        when(roleRepository.findByName(Roles.USER)).thenReturn(Optional.of(role));

        RegisterResponse response = authService.register(request);

        assertNotNull(response);
        assertEquals(1L, response.getId());
        assertEquals("user01", response.getUsername());
        assertEquals("user01@example.com", response.getEmail());
        assertEquals("SportHub User", response.getFullName());

        verify(userRepository).save(any(User.class));
        verify(userRoleRepository).save(any(UserRole.class));
        verify(rankScope).initialize(any(User.class));
        var order = inOrder(rankInitialization, userRepository, rankScope);
        order.verify(rankInitialization).prepare();
        order.verify(userRepository).save(any(User.class));
        order.verify(rankScope).initialize(any(User.class));
    }

    @Test
    void register_duplicateUsername_shouldThrowConflict() {
        RegisterRequest request = createRegisterRequest();

        when(userRepository.existsByUsername(request.getUsername())).thenReturn(true);

        ConflictException exception =
                assertThrows(ConflictException.class, () -> authService.register(request));

        assertEquals("Username đã tồn tại", exception.getMessage());

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void register_duplicateEmail_shouldThrowConflict() {
        RegisterRequest request = createRegisterRequest();

        when(userRepository.existsByUsername(request.getUsername())).thenReturn(false);
        when(userRepository.existsByEmail(request.getEmail())).thenReturn(true);

        ConflictException exception =
                assertThrows(ConflictException.class, () -> authService.register(request));

        assertEquals("Email đã tồn tại", exception.getMessage());

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void login_success() {
        LoginRequest request = new LoginRequest();
        request.setUsername("admin01");
        request.setPassword("12345678");

        UserDetails userDetails =
                org.springframework.security.core.userdetails.User.withUsername("admin01")
                        .password("hashed-password")
                        .authorities(
                                List.of(
                                        new SimpleGrantedAuthority("ROLE_ADMIN"),
                                        new SimpleGrantedAuthority("VIEW_USERS"),
                                        new SimpleGrantedAuthority("CREATE_SPORT")))
                        .build();

        Authentication authentication = mock(Authentication.class);

        when(authentication.getPrincipal()).thenReturn(userDetails);
        when(authenticationManager.authenticate(any())).thenReturn(authentication);

        User user = new User();
        user.setId(3L);
        user.setUsername("admin01");
        user.setEmail("admin01@example.com");

        when(userRepository.findByUsername("admin01")).thenReturn(Optional.of(user));
        when(jwtService.generateToken(userDetails, 3L, "admin01@example.com"))
                .thenReturn("fake-jwt-token");

        LoginResponse response = authService.login(request);

        assertEquals("fake-jwt-token", response.getAccessToken());
        assertEquals("Bearer", response.getTokenType());
        assertEquals(3L, response.getUserId());
        assertEquals("admin01", response.getUsername());

        assertTrue(response.getRoles().contains("ROLE_ADMIN"));
        assertTrue(response.getPermissions().contains("VIEW_USERS"));
        assertTrue(response.getPermissions().contains("CREATE_SPORT"));
    }

    @Test
    void login_badCredentials_shouldThrowException() {
        LoginRequest request = new LoginRequest();
        request.setUsername("admin01");
        request.setPassword("wrong-password");

        when(authenticationManager.authenticate(any()))
                .thenThrow(new BadCredentialsException("Bad credentials"));

        assertThrows(BadCredentialsException.class, () -> authService.login(request));

        verify(jwtService, never()).generateToken(any(), any(), any());
    }

    private RegisterRequest createRegisterRequest() {
        RegisterRequest request = new RegisterRequest();

        request.setUsername("user01");
        request.setEmail("user01@example.com");
        request.setPassword("12345678");
        request.setFullName("SportHub User");

        return request;
    }
}
