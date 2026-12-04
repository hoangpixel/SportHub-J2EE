package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.sporthub.controller.AuthController;
import com.sporthub.dto.request.*;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.security.JwtService;
import jakarta.persistence.EntityManager;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;

class AccountCreationRankIntegrationTest {
    static <T> T proxy(T target, PlatformTransactionManager manager, Class<T> type) {
        var factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(
                new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        return type.cast(factory.getProxy());
    }

    static class Fixture {
        UserRepository users = mock(UserRepository.class);
        RoleRepository roles = mock(RoleRepository.class);
        UserRoleRepository links = mock(UserRoleRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AccountRankInitialization init = mock(AccountRankInitialization.class);
        AccountRankInitialization.Prepared scope = mock(AccountRankInitialization.Prepared.class);
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        AuthService auth;

        Fixture() {
            when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus(true));
            when(init.prepare()).thenReturn(scope);
            when(encoder.encode(any())).thenReturn("synthetic encoded value");
            when(links.save(any())).thenAnswer(call -> call.getArgument(0));
            var role = new Role();
            role.setId(1L);
            role.setName("USER");
            when(roles.findByName("USER")).thenReturn(Optional.of(role));
            when(users.save(any(User.class)))
                    .thenAnswer(
                            call -> {
                                User u = call.getArgument(0);
                                u.setId(7L);
                                return u;
                            });
            auth =
                    proxy(
                            new AuthService(
                                    users,
                                    roles,
                                    links,
                                    mock(AuthenticationManager.class),
                                    mock(JwtService.class),
                                    encoder,
                                    init),
                            tx,
                            AuthService.class);
        }

        RegisterRequest request() {
            var r = new RegisterRequest();
            r.setUsername("fixtureUser");
            r.setEmail("fixture@test.invalid");
            r.setPassword("synthetic-test-input");
            r.setFullName("Fixture");
            return r;
        }
    }

    @Test
    void registrationReturnsOnlyAfterInitializationAndAdviceCommit() {
        var f = new Fixture();
        assertEquals(201, new AuthController(f.auth).register(f.request()).getStatusCode().value());
        var order = inOrder(f.init, f.users, f.links, f.scope, f.tx);
        order.verify(f.init).prepare();
        order.verify(f.users).save(any(User.class));
        order.verify(f.links).save(any());
        order.verify(f.scope).initialize(any(User.class));
        order.verify(f.tx).commit(any());
        verify(f.tx, never()).rollback(any());
    }

    @Test
    void initializationFailureRollsBackOwningRegistrationAdvice() {
        var f = new Fixture();
        doThrow(new IllegalStateException("injected Rank failure")).when(f.scope).initialize(any());
        assertThrows(
                IllegalStateException.class,
                () -> new AuthController(f.auth).register(f.request()));
        verify(f.tx).rollback(any());
        verify(f.tx, never()).commit(any());
        verify(f.scope, times(1)).initialize(any());
    }

    @Test
    void preparationFailureCannotPersistAccount() {
        var f = new Fixture();
        when(f.init.prepare()).thenThrow(new IllegalStateException("unavailable schema"));
        assertThrows(IllegalStateException.class, () -> f.auth.register(f.request()));
        verify(f.users, never()).save(any());
        verify(f.tx).rollback(any());
    }

    @Test
    void commitFailureCannotBecomeHttp201() {
        var f = new Fixture();
        doThrow(new TransactionSystemException("injected commit failure")).when(f.tx).commit(any());
        assertThrows(
                TransactionSystemException.class,
                () -> new AuthController(f.auth).register(f.request()));
        verify(f.scope).initialize(any());
    }

    @Test
    void adminAccountUsesSameInitializerAndExistingPasswordAndRoleFlow() {
        var f = new Fixture();
        when(f.users.findWithRolesById(7L)).thenAnswer(call -> Optional.of(saved));
        doAnswer(
                        call -> {
                            saved = call.getArgument(0);
                            saved.setId(7L);
                            return saved;
                        })
                .when(f.users)
                .save(any(User.class));
        var service =
                new UserService(
                        f.users,
                        f.roles,
                        f.links,
                        f.encoder,
                        mock(PermissionRepository.class),
                        mock(AzureBlobStorageService.class),
                        mock(EntityManager.class),
                        f.init);
        var api = proxy(service, f.tx, UserService.class);
        var request = new CreateAdminUserRequest();
        request.setUsername("fixtureAdminUser");
        request.setEmail("fixture@test.invalid");
        request.setPassword("synthetic-test-input");
        request.setRoles(Set.of("USER"));
        assertEquals(7L, api.createUser(request).getId());
        assertEquals("synthetic encoded value", saved.getPasswordHash());
        assertEquals(1, saved.getUserRoles().size());
        var order = inOrder(f.init, f.users, f.scope, f.tx);
        order.verify(f.init).prepare();
        order.verify(f.users).save(any(User.class));
        order.verify(f.scope).initialize(saved);
        order.verify(f.tx).commit(any());
        clearInvocations(f.tx);
        doThrow(new IllegalStateException("injected initialization"))
                .when(f.scope)
                .initialize(any());
        assertThrows(IllegalStateException.class, () -> api.createUser(request));
        verify(f.tx).rollback(any());
        verify(f.tx, never()).commit(any());
    }

    User saved;
}
