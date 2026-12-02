package com.sporthub.batch;

import com.sporthub.batch.shared.BatchAccess;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.enums.UserStatus;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class BatchAccessTest {
    @Test void persistedActiveUserAndExactPermissionAreRequiredForEveryOperation(){var users=mock(UserRepository.class);var permissions=mock(PermissionRepository.class);var actor=new User();actor.setId(7L);actor.setUsername("actor");var grant=new Permission();grant.setCode("CREATE_USER");when(users.findByUsername("actor")).thenReturn(Optional.of(actor));when(permissions.findPermissionsByUsername("actor")).thenReturn(List.of(grant));var access=new BatchAccess(users,permissions);assertEquals(7L,access.require("actor","CREATE_USER"));assertThrows(SecurityException.class,()->access.require("actor","MANAGE_RANK_SEASONS"));actor.setStatus(UserStatus.INACTIVE);assertThrows(SecurityException.class,()->access.require("actor","CREATE_USER"));actor.setStatus(UserStatus.ACTIVE);when(permissions.findPermissionsByUsername("actor")).thenReturn(List.of());assertThrows(SecurityException.class,()->access.require("actor","CREATE_USER"));}
}
