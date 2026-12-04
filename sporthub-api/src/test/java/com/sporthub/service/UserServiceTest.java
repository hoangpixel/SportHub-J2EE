package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.sporthub.dto.request.ChangePasswordRequest;
import com.sporthub.dto.request.UpdateUserStatusRequest;
import com.sporthub.dto.response.UserResponse;
import com.sporthub.entity.User;
import com.sporthub.entity.UserProfile;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.PermissionRepository;
import com.sporthub.repository.UserRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.multipart.MultipartFile;

@ExtendWith(MockitoExtension.class)
public class UserServiceTest {
    @Mock private UserRepository userRepository;

    @Mock private PasswordEncoder passwordEncoder;

    @Mock private AzureBlobStorageService azureBlobStorageService;

    @Mock private PermissionRepository permissionRepository;
    @Mock private jakarta.persistence.EntityManager entityManager;

    private UserService userService;

    @BeforeEach
    void setUp() {
        userService =
                new UserService(
                        userRepository,
                        null,
                        null,
                        passwordEncoder,
                        permissionRepository,
                        azureBlobStorageService,
                        entityManager,
                        mock(AccountRankInitialization.class));
    }

    private User createUser() {
        User user = new User();
        user.setId(1L);
        user.setUsername("user01");
        user.setEmail("user01@gmail.com");
        user.setPasswordHash("hased-password");
        user.setStatus(UserStatus.ACTIVE);
        return user;
    }

    private ChangePasswordRequest createChangePasswordRequest() {
        ChangePasswordRequest request = new ChangePasswordRequest();
        request.setOldPassword("87654321");
        request.setNewPassword("12345678");
        request.setConfirmPassword("12345678");
        return request;
    }

    @Test
    void update_status_success() {
        Long id = 1L;
        UpdateUserStatusRequest request = new UpdateUserStatusRequest();
        request.setStatus(UserStatus.INACTIVE);

        User user = createUser();

        when(userRepository.findById(id)).thenReturn(Optional.of(user));
        when(permissionRepository.findPermissionsByUsername("user01")).thenReturn(List.of());

        UserResponse response = userService.updateStatus(id, request);

        assertEquals(UserStatus.INACTIVE, user.getStatus());
        verify(userRepository).save(user);
    }

    @Test
    void update_status_user_not_found_shouldThrowException() {
        Long id = 1L;
        UpdateUserStatusRequest request = new UpdateUserStatusRequest();
        request.setStatus(UserStatus.INACTIVE);

        when(userRepository.findById(id)).thenReturn(Optional.empty());

        ResourceNotFoundException exception =
                assertThrows(
                        ResourceNotFoundException.class,
                        () -> userService.updateStatus(id, request));

        assertEquals("Không tìm thấy user có id = " + id, exception.getMessage());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void update_password_success() {

        ChangePasswordRequest request = createChangePasswordRequest();

        User user = createUser();

        when(userRepository.findLockedByUsername("user01")).thenReturn(Optional.of(user));

        when(passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash()))
                .thenReturn(true);

        when(passwordEncoder.matches(request.getNewPassword(), user.getPasswordHash()))
                .thenReturn(false);

        when(passwordEncoder.encode(request.getNewPassword())).thenReturn("new-hashed-password");

        userService.changePassword("user01", request);

        assertEquals("new-hashed-password", user.getPasswordHash());

        verify(passwordEncoder).encode(request.getNewPassword());
        verify(userRepository).save(user);
    }

    @Test
    void update_password_but_wrong_oldPassword() {
        ChangePasswordRequest request = createChangePasswordRequest();
        User user = createUser();

        when(userRepository.findLockedByUsername("user01")).thenReturn(Optional.of(user));

        when(passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash()))
                .thenReturn(false);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> userService.changePassword("user01", request));

        assertEquals("Mật khẩu cũ không chính xác", exception.getMessage());

        verify(passwordEncoder, never()).encode(anyString());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void update_password_but_newPassword_and_confirmPassword_no_duplicate() {
        ChangePasswordRequest request = createChangePasswordRequest();
        request.setConfirmPassword("11111111");

        User user = createUser();

        when(userRepository.findLockedByUsername("user01")).thenReturn(Optional.of(user));

        when(passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash()))
                .thenReturn(true);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> userService.changePassword("user01", request));

        assertEquals("Xác nhận mật khẩu không khớp", exception.getMessage());

        verify(passwordEncoder, never()).encode(anyString());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void update_password_but_newPassword_and_userPassword_duplicate() {
        ChangePasswordRequest request = createChangePasswordRequest();
        User user = createUser();

        when(userRepository.findLockedByUsername("user01")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash()))
                .thenReturn(true);
        when(passwordEncoder.matches(request.getNewPassword(), user.getPasswordHash()))
                .thenReturn(true);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> userService.changePassword("user01", request));

        assertEquals("Mật khẩu mới không được trùng mật khẩu cũ", exception.getMessage());

        verify(passwordEncoder, never()).encode(anyString());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void googleOnlyAccountCreatesFirstPasswordWithoutOldPassword() {
        User user = createUser();
        user.setPasswordHash(null);
        ChangePasswordRequest request = createChangePasswordRequest();
        request.setOldPassword(null);
        when(userRepository.findLockedByUsername("user01")).thenReturn(Optional.of(user));
        when(passwordEncoder.encode(request.getNewPassword())).thenReturn("encoded-first-password");
        userService.changePassword("user01", request);
        assertEquals("encoded-first-password", user.getPasswordHash());
        verify(passwordEncoder, never()).matches(any(), any());
        verify(userRepository).save(user);
    }

    @Test
    void googleOnlyAccountRejectsMismatchedConfirmation() {
        User user = createUser();
        user.setPasswordHash(null);
        ChangePasswordRequest request = createChangePasswordRequest();
        request.setOldPassword(null);
        request.setConfirmPassword("different-password");
        when(userRepository.findLockedByUsername("user01")).thenReturn(Optional.of(user));
        assertThrows(
                IllegalArgumentException.class,
                () -> userService.changePassword("user01", request));
        verifyNoInteractions(passwordEncoder);
        verify(userRepository, never()).save(any());
        assertNull(user.getPasswordHash());
    }

    @Test
    void googleOnlyAccountRejectsShortFirstPassword() {
        User user = createUser();
        user.setPasswordHash(null);
        ChangePasswordRequest request = createChangePasswordRequest();
        request.setOldPassword(null);
        request.setNewPassword("short");
        request.setConfirmPassword("short");
        when(userRepository.findLockedByUsername("user01")).thenReturn(Optional.of(user));
        assertThrows(
                IllegalArgumentException.class,
                () -> userService.changePassword("user01", request));
        verifyNoInteractions(passwordEncoder);
        verify(userRepository, never()).save(any());
    }

    @Test
    void existingPasswordCannotBeOverwrittenByOmittingOldPassword() {
        User user = createUser();
        when(userRepository.findLockedByUsername("user01")).thenReturn(Optional.of(user));
        for (String old : java.util.Arrays.asList(null, "", "   ")) {
            ChangePasswordRequest request = createChangePasswordRequest();
            request.setOldPassword(old);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> userService.changePassword("user01", request));
        }
        assertEquals("hased-password", user.getPasswordHash());
        verifyNoInteractions(passwordEncoder);
        verify(userRepository, never()).save(any());
    }

    @Test
    void profileExposesPasswordPresenceWithoutPasswordHash() {
        User user = createUser();
        when(userRepository.findWithRolesByUsername("user01")).thenReturn(Optional.of(user));
        when(permissionRepository.findPermissionsByUsername("user01")).thenReturn(List.of());
        assertTrue(userService.getCurrentUser("user01").isHasPassword());
        user.setPasswordHash(null);
        assertFalse(userService.getCurrentUser("user01").isHasPassword());
    }

    @Test
    void update_avatar_existing_profile_success() {
        User user = createUser();
        UserProfile userProfile = new UserProfile();
        userProfile.setUser(user);
        user.setProfile(userProfile);

        MultipartFile file =
                new MockMultipartFile("file", "image.jpg", "image/jpeg", "image".getBytes());

        String imageUrl =
                "https://fake-storage.blob.core.windows.net/"
                        + "sporthub-images/avatars/avatar.jpg";

        when(userRepository.findByUsername("user01")).thenReturn(Optional.of(user));
        when(azureBlobStorageService.uploadImage(file, "avatars")).thenReturn(imageUrl);

        UserResponse reponse = userService.updateAvatar("user01", file);

        assertEquals(imageUrl, user.getProfile().getAvatarUrl());

        verify(azureBlobStorageService).uploadImage(file, "avatars");
        verify(userRepository).save(user);
    }

    @Test
    void update_avatar_without_profile_should_create_profile() {
        MultipartFile file =
                new MockMultipartFile("file", "image.jpg", "image/jpeg", "image".getBytes());

        User user = createUser();
        user.setProfile(null);

        String imageUrl =
                "https://fake-storage.blob.core.windows.net/"
                        + "sporthub-images/avatars/avatar.jpg";

        when(userRepository.findByUsername("user01")).thenReturn(Optional.of(user));
        when(azureBlobStorageService.uploadImage(file, "avatars")).thenReturn(imageUrl);

        UserResponse response = userService.updateAvatar("user01", file);

        assertNotNull(user.getProfile());
        assertEquals(user, user.getProfile().getUser());
        assertEquals(imageUrl, user.getProfile().getAvatarUrl());

        verify(azureBlobStorageService).uploadImage(file, "avatars");
        verify(userRepository).save(user);
    }

    @Test
    void update_avatar_not_found_shouldThrowException() {
        MultipartFile file =
                new MockMultipartFile("file", "image.jpg", "image/jpeg", "image".getBytes());
        when(userRepository.findByUsername("user01")).thenReturn(Optional.empty());

        ResourceNotFoundException exception =
                assertThrows(
                        ResourceNotFoundException.class,
                        () -> userService.updateAvatar("user01", file));

        assertEquals("Không tìm thấy người dùng", exception.getMessage());

        verify(azureBlobStorageService, never()).uploadImage(any(), anyString());
        verify(userRepository, never()).save(any(User.class));
    }
}
