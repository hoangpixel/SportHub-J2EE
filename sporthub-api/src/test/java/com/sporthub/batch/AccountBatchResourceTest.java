package com.sporthub.batch;

import com.sporthub.batch.accounts.*;
import com.sporthub.dto.request.CreateAdminUserRequest;
import com.sporthub.repository.UserRepository;
import com.sporthub.service.UserService;
import jakarta.validation.Validation;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccountBatchResourceTest {
    @Test
    void mandatoryPasswordUsesExistingValidationAndWriterWithOnlyUserRole() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var service = mock(UserService.class);
            var users = mock(UserRepository.class);
            var resource = new AccountBatchResource(service, users, factory.getValidator());
            assertTrue(
                    resource.validate(
                                    List.of(
                                            "player01",
                                            "player@example.test",
                                            "Player",
                                            "Private123!"))
                            .isEmpty());
            assertTrue(
                    resource.validate(List.of("player01", "bad", "Player", "short"))
                            .contains("INVALID_PASSWORD"));
            assertEquals(List.of("COLUMN_COUNT"), resource.validate(List.of("player01", "x", "y")));
            assertTrue(
                    resource.validate(
                                    List.of(
                                            "player01",
                                            "player@example.test",
                                            "Player",
                                            "p".repeat(73)))
                            .contains("INVALID_PASSWORD"));
            resource.write(List.of("player01", "player@example.test", "Player", "Private123!"));
            var captured = org.mockito.ArgumentCaptor.forClass(CreateAdminUserRequest.class);
            verify(service).createUser(captured.capture());
            assertEquals(Set.of("USER"), captured.getValue().getRoles());
            assertEquals("Private123!", captured.getValue().getPassword());
            assertEquals("Player", captured.getValue().getFullName());
            assertFalse(resource.exportColumns().contains("password"));
            assertFalse(resource.exportColumns().contains("passwordHash"));
            assertEquals(Set.of("password"), resource.secretColumns());
            when(users.existsByUsername("player01")).thenReturn(true);
            assertTrue(
                    resource.validate(
                                    List.of(
                                            "player01",
                                            "player@example.test",
                                            "Player",
                                            "Private123!"))
                            .contains("USERNAME_EXISTS"));
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            resource.write(
                                    List.of(
                                            "player01",
                                            "player@example.test",
                                            "Player",
                                            "Private123!")));
            verifyNoMoreInteractions(service);
        }
    }
}
