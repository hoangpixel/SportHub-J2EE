package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.sporthub.repository.*;
import com.sporthub.service.mail.MailService;
import com.sporthub.service.password.*;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

class PasswordResetDisabledTest {
    @Test
    void disabledFeatureRejectsEveryOperationBeforeAnyDatabaseOrMailAccess() {
        var users = mock(UserRepository.class);
        var challenges = mock(PasswordResetChallengeRepository.class);
        var em = mock(EntityManager.class);
        var mail = mock(MailService.class);
        var executor = mock(Executor.class);
        var encoder = mock(PasswordEncoder.class);
        var manager = mock(PlatformTransactionManager.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<Clock> clocks = mock(ObjectProvider.class);
        var service =
                new PasswordResetService(
                        users,
                        challenges,
                        em,
                        new PasswordResetCrypto("", false),
                        encoder,
                        mail,
                        executor,
                        clocks,
                        manager);
        assertEquals(
                503,
                assertThrows(
                                PasswordResetFault.class,
                                () -> service.request("p@example.invalid", "192.0.2.1"))
                        .getStatus());
        assertEquals(
                503,
                assertThrows(
                                PasswordResetFault.class,
                                () ->
                                        service.verify(
                                                "p@example.invalid",
                                                "challenge",
                                                "123456",
                                                "192.0.2.1"))
                        .getStatus());
        assertEquals(
                503,
                assertThrows(
                                PasswordResetFault.class,
                                () ->
                                        service.reset(
                                                "p@example.invalid",
                                                "A".repeat(43),
                                                "new-password",
                                                "new-password",
                                                "192.0.2.1"))
                        .getStatus());
        verifyNoInteractions(users, challenges, em, mail, executor, encoder, manager);
    }
}
