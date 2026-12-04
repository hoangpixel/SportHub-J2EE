package com.sporthub.batch;

import com.sporthub.batch.accounts.AccountRankCatchUp;
import com.sporthub.batch.shared.*;
import com.sporthub.service.AccountRankInitialization;
import com.sporthub.repository.UserRepository;
import com.sporthub.entity.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class AccountRankCatchUpTest {
    @Test
    void accountPermissionDoesNotGrantRankAction() {
        var access = mock(BatchAccess.class);
        var users = mock(UserRepository.class);
        var ranks = mock(AccountRankInitialization.class);
        var gate = mock(BatchLineageGate.class);
        when(access.require("admin", "MANAGE_RANK_SEASONS")).thenThrow(new SecurityException());
        var action = new AccountRankCatchUp(access, users, ranks, gate);
        assertThrows(SecurityException.class, () -> action.initialize("admin", 7));
        verifyNoInteractions(users, ranks, gate);
    }

    @Test
    void onlyActiveUserRoleUsesExistingParticipantWithoutAnotherRankAlgorithm() {
        var access = mock(BatchAccess.class);
        var users = mock(UserRepository.class);
        var ranks = mock(AccountRankInitialization.class);
        var scope = mock(AccountRankInitialization.Prepared.class);
        var gate = mock(BatchLineageGate.class);
        when(ranks.prepare()).thenReturn(scope);
        when(scope.deferredSportIds()).thenReturn(List.of(2L));
        var user = new User();
        user.setId(7L);
        var role = new Role();
        role.setName("USER");
        var link = new UserRole();
        link.setRole(role);
        user.getUserRoles().add(link);
        when(users.findLockedById(7L)).thenReturn(Optional.of(user));
        var action = new AccountRankCatchUp(access, users, ranks, gate);
        assertEquals(Map.of("deferredSportIds", List.of(2L)), action.initialize("admin", 7));
        verify(scope).initialize(user);
        role.setName("ADMIN");
        assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> action.initialize("admin", 7));
        verify(scope, times(1)).initialize(user);
    }
}
