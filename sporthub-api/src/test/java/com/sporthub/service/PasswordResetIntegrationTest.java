package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.sporthub.dto.request.*;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.repository.*;
import com.sporthub.security.*;
import com.sporthub.service.mail.*;
import com.sporthub.service.password.*;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.*;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.*;

@DataJpaTest(
        properties = {
            "spring.jpa.hibernate.ddl-auto=create-drop",
            "spring.jpa.show-sql=false",
            "logging.level.root=ERROR",
            "logging.level.org.hibernate.SQL=OFF",
            "security.password-reset.enabled=true",
            "security.password-reset.hmac-secret=MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE=",
            "jwt.secret=c3BvcnRodWItdGVzdC1zaWduaW5nLWtleS0wMTIzNDU2Nzg5MDEyMzQ1Njc4OQ==",
            "jwt.expiration=600000"
        },
        showSql = false)
@Import({
    PasswordResetService.class,
    PasswordResetCrypto.class,
    AuthService.class,
    UserService.class,
    CustomUserDetailsService.class,
    JwtService.class,
    GoogleAuthIntegrationTest.Config.class,
    PasswordResetIntegrationTest.Config.class
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PasswordResetIntegrationTest {
    static class MutableClock extends Clock {
        final AtomicReference<Instant> time =
                new AtomicReference<>(Instant.parse("2030-01-01T00:00:00Z"));

        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        public Clock withZone(ZoneId zone) {
            return this;
        }

        public Instant instant() {
            return time.get();
        }
    }

    static class MailQueue implements java.util.concurrent.Executor {
        final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();
        boolean inline = true, reject;

        public void execute(Runnable task) {
            if (reject) throw new RejectedExecutionException();
            if (inline) task.run();
            else tasks.add(task);
        }

        void drain() {
            for (Runnable task; (task = tasks.poll()) != null; ) task.run();
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        MutableClock resetClock() {
            return new MutableClock();
        }

        @Bean("passwordResetExecutor")
        MailQueue queue() {
            return new MailQueue();
        }
    }

    @Autowired PasswordResetService reset;
    @Autowired PasswordResetChallengeRepository challenges;
    @Autowired UserRepository users;
    @Autowired UserAuthProviderRepository providers;
    @Autowired PasswordEncoder encoder;
    @Autowired AuthService auth;
    @Autowired UserService userService;
    @Autowired JwtService jwt;
    @Autowired CustomUserDetailsService details;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @Autowired MutableClock clock;
    @Autowired MailQueue queue;
    @MockBean AccountRankInitialization rankInitialization;
    @MockBean MailService mail;
    @MockBean AzureBlobStorageService storage;
    String email;
    Long id;
    final AtomicReference<String> code = new AtomicReference<>();

    <T> T tx(java.util.function.Supplier<T> work) {
        var t = new TransactionTemplate(manager);
        t.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return t.execute(s -> work.get());
    }

    @BeforeEach
    void seed() {
        clock.time.set(Instant.parse("2030-01-01T00:00:00Z"));
        queue.inline = true;
        queue.reject = false;
        queue.tasks.clear();
        code.set(null);
        email = "reset" + UUID.randomUUID().toString().replace("-", "") + "@example.invalid";
        id =
                tx(
                        () -> {
                            var u = new User();
                            u.setEmail(email);
                            u.setUsername(email.split("@")[0]);
                            u.setPasswordHash(encoder.encode("old-password"));
                            users.saveAndFlush(u);
                            return u.getId();
                        });
        doAnswer(
                        call -> {
                            assertFalse(
                                    TransactionSynchronizationManager.isActualTransactionActive(),
                                    "SMTP must run outside database locks/transaction");
                            var matcher =
                                    java.util.regex.Pattern.compile("(?<![0-9])[0-9]{6}(?![0-9])")
                                            .matcher(call.getArgument(2, String.class));
                            assertTrue(matcher.find());
                            code.set(matcher.group());
                            return null;
                        })
                .when(mail)
                .sendText(anyString(), anyString(), anyString());
    }

    @AfterEach
    void cleanup() {
        queue.tasks.clear();
        tx(
                () -> {
                    challenges.deleteAllInBatch();
                    em.createQuery("delete from PasswordResetRateBucket").executeUpdate();
                    em.createQuery("delete from UserAuthProvider p where p.user.id=:id")
                            .setParameter("id", id)
                            .executeUpdate();
                    users.deleteById(id);
                    return null;
                });
    }

    void request() {
        reset.request(email, "192.0.2.1");
    }

    PasswordResetService.Grant grant() {
        request();
        return reset.verify(email, challenge().getNonce(), code.get(), "192.0.2.1");
    }

    PasswordResetChallenge challenge() {
        return tx(() -> challenges.findByUser_Id(id).orElseThrow());
    }

    String wrong() {
        return "000000".equals(code.get()) ? "111111" : "000000";
    }

    void invalid(Runnable work) {
        assertEquals(400, assertThrows(PasswordResetFault.class, work::run).getStatus());
    }

    void complete(String token) {
        reset.reset(email, token, "new-password", "new-password", "192.0.2.1");
    }

    com.sporthub.dto.response.LoginResponse login(String password) {
        var input = new LoginRequest();
        input.setUsername(email);
        input.setPassword(password);
        return auth.login(input);
    }

    @Test
    void fullResetChangesPasswordRevokesJwtAndConsumesAllProof() {
        var old = login("old-password").getAccessToken();
        var g = grant();
        assertNotEquals(code.get(), challenge().getOtpMac());
        assertNull(challenge().getOtpMac());
        assertNotEquals(g.resetToken(), challenge().getGrantHash());
        complete(g.resetToken());
        assertThrows(BadCredentialsException.class, () -> login("old-password"));
        var fresh = login("new-password").getAccessToken();
        var current = details.loadUserByUsername(jwt.extractUsername(fresh));
        assertFalse(jwt.isTokenValid(old, current));
        assertTrue(jwt.isTokenValid(fresh, current));
        assertEquals("CONSUMED", challenge().getState());
        assertNull(challenge().getGrantHash());
        invalid(() -> complete(g.resetToken()));
        invalid(() -> reset.verify(email, challenge().getNonce(), code.get(), "192.0.2.1"));
    }

    @Test
    void unknownDisabledAndGoogleOnlyHaveIdenticalGenericResponseAndNoMail() {
        var expected = reset.request("absent@example.invalid", "192.0.2.1");
        tx(
                () -> {
                    users.findById(id).orElseThrow().setPasswordHash(null);
                    return null;
                });
        assertEquals(expected.message(), reset.request(email, "192.0.2.1").message());
        assertEquals(0, challenges.count());
        tx(
                () -> {
                    var u = users.findById(id).orElseThrow();
                    assertNull(u.getPasswordHash());
                    u.setStatus(UserStatus.INACTIVE);
                    return null;
                });
        assertEquals(expected.message(), reset.request(email, "192.0.2.1").message());
        verifyNoInteractions(mail);
    }

    @Test
    void wrongOtpAttemptsCommitAndFifthRevokesChallenge() {
        request();
        for (int i = 1; i <= 5; i++) {
            invalid(() -> reset.verify(email, challenge().getNonce(), wrong(), "192.0.2.1"));
            assertEquals(i, challenge().getAttempts());
        }
        invalid(() -> reset.verify(email, challenge().getNonce(), code.get(), "192.0.2.1"));
        assertEquals("REVOKED", challenge().getState());
    }

    @Test
    void expirationAtExactFiveMinutesIsRejected() {
        request();
        clock.time.set(clock.instant().plusSeconds(300));
        invalid(() -> reset.verify(email, challenge().getNonce(), code.get(), "192.0.2.1"));
    }

    @Test
    void successfulVerifyConsumesOtpImmediately() {
        var g = grant();
        assertEquals(43, g.resetToken().length());
        invalid(() -> reset.verify(email, challenge().getNonce(), code.get(), "192.0.2.1"));
    }

    @Test
    void expiredInvalidAndCrossAccountGrantCannotReset() {
        var g = grant();
        invalid(() -> complete("x".repeat(43)));
        invalid(
                () ->
                        reset.reset(
                                "absent@example.invalid",
                                g.resetToken(),
                                "new-password",
                                "new-password",
                                "192.0.2.1"));
        clock.time.set(clock.instant().plusSeconds(300));
        invalid(() -> complete(g.resetToken()));
        assertNotNull(login("old-password"));
    }

    @Test
    void cooldownAndResendInvalidateOldOtpAndGrant() {
        request();
        String first = code.get(), nonce = challenge().getNonce();
        request();
        assertEquals(nonce, challenge().getNonce());
        verify(mail, times(1)).sendText(anyString(), anyString(), anyString());
        var g = reset.verify(email, challenge().getNonce(), first, "192.0.2.1");
        clock.time.set(clock.instant().plusSeconds(60));
        request();
        assertNotEquals(nonce, challenge().getNonce());
        invalid(() -> complete(g.resetToken()));
        invalid(() -> reset.verify(email, nonce, first, "192.0.2.1"));
        if (!first.equals(code.get()))
            invalid(() -> reset.verify(email, challenge().getNonce(), first, "192.0.2.1"));
        assertNotNull(reset.verify(email, challenge().getNonce(), code.get(), "192.0.2.1"));
    }

    @Test
    void accountAndEmailHourlyRequestLimitsApplyAcrossIps() {
        for (int i = 0; i < 4; i++) {
            reset.request(email, "192.0.2." + (i + 1));
            clock.time.set(clock.instant().plusSeconds(60));
        }
        verify(mail, times(3)).sendText(anyString(), anyString(), anyString());
        clock.time.set(clock.instant().plusSeconds(3600));
        request();
        verify(mail, times(4)).sendText(anyString(), anyString(), anyString());
    }

    @Test
    void ipLimitAppliesToUnknownEmailsAndVerifyRateIsBounded() {
        for (int i = 0; i < 10; i++) reset.request("missing" + i + "@example.invalid", "192.0.2.1");
        request();
        verifyNoInteractions(mail);
        for (int i = 0; i < 15; i++)
            invalid(
                    () ->
                            reset.verify(
                                    "unknown@example.invalid",
                                    "00000000-0000-0000-0000-000000000000",
                                    "123456",
                                    "192.0.2.9"));
        assertEquals(
                429,
                assertThrows(
                                PasswordResetFault.class,
                                () ->
                                        reset.verify(
                                                "unknown@example.invalid",
                                                "00000000-0000-0000-0000-000000000000",
                                                "123456",
                                                "192.0.2.9"))
                        .getStatus());
    }

    @Test
    void smtpFailureRevokesOnlyCurrentChallengeAndRemainsGeneric() {
        doThrow(new MailDeliveryException(MailDeliveryException.Failure.CONNECTION))
                .when(mail)
                .sendText(anyString(), anyString(), anyString());
        assertEquals(PasswordResetService.GENERIC, reset.request(email, "192.0.2.1").message());
        assertEquals("REVOKED", challenge().getState());
        invalid(() -> reset.verify(email, challenge().getNonce(), "123456", "192.0.2.1"));
        verify(mail, times(1)).sendText(anyString(), anyString(), anyString());
    }

    @Test
    void exhaustedQueueDoesNotSendOrLeaveAUsableOtp() {
        queue.reject = true;
        assertEquals(PasswordResetService.GENERIC, reset.request(email, "192.0.2.1").message());
        assertEquals("REVOKED", challenge().getState());
        assertNull(challenge().getOtpMac());
        verifyNoInteractions(mail);
    }

    @Test
    void resetGrantGuessingIsRateLimitedOnBackend() {
        grant();
        for (int i = 0; i < 10; i++) invalid(() -> complete("x".repeat(43)));
        assertEquals(
                429,
                assertThrows(PasswordResetFault.class, () -> complete("x".repeat(43))).getStatus());
        assertNotNull(login("old-password"));
    }

    @Test
    void queuedExpiredOrSupersededMailIsNotSent() {
        queue.inline = false;
        request();
        String firstNonce = challenge().getNonce();
        clock.time.set(clock.instant().plusSeconds(60));
        request();
        assertNotEquals(firstNonce, challenge().getNonce());
        queue.drain();
        verify(mail, times(1)).sendText(anyString(), anyString(), anyString());
        clock.time.set(clock.instant().plusSeconds(60));
        request();
        clock.time.set(clock.instant().plusSeconds(300));
        queue.drain();
        verify(mail, times(1)).sendText(anyString(), anyString(), anyString());
        assertEquals("REVOKED", challenge().getState());
    }

    @Test
    void changePasswordInvalidatesOutstandingResetAndJwt() {
        var old = login("old-password").getAccessToken();
        var g = grant();
        var change = new ChangePasswordRequest();
        change.setOldPassword("old-password");
        change.setNewPassword("changed-password");
        change.setConfirmPassword("changed-password");
        userService.changePassword(users.findById(id).orElseThrow().getUsername(), change);
        invalid(() -> complete(g.resetToken()));
        assertFalse(jwt.isTokenValid(old, details.loadUserByUsername(jwt.extractUsername(old))));
        assertNotNull(login("changed-password"));
    }

    @Test
    void passwordConfirmationAndBcryptByteLimitsAreEnforced() {
        var g = grant();
        invalid(
                () ->
                        reset.reset(
                                email,
                                g.resetToken(),
                                "new-password",
                                "different-password",
                                "192.0.2.1"));
        invalid(
                () ->
                        reset.reset(
                                email,
                                g.resetToken(),
                                "é".repeat(40),
                                "é".repeat(40),
                                "192.0.2.1"));
        invalid(() -> complete(null));
        assertNotNull(login("old-password"));
    }

    @Test
    void hmacStorageNeverContainsRawOtpOrEmailIpBucketKeys() {
        request();
        var c = challenge();
        assertEquals(64, c.getOtpMac().length());
        assertNotEquals(code.get(), c.getOtpMac());
        assertEquals(36, c.getNonce().length());
        tx(
                () -> {
                    var keys =
                            em.createQuery(
                                            "select b.bucketKey from PasswordResetRateBucket b",
                                            String.class)
                                    .getResultList();
                    assertEquals(3, keys.size());
                    for (String key : keys) assertTrue(key.matches("[0-9a-f]{64}"));
                    return null;
                });
    }

    @Test
    void emailChangeInvalidatesDestinationBoundGrant() {
        var g = grant();
        String changed = "changed" + email;
        tx(
                () -> {
                    users.findById(id).orElseThrow().setEmail(changed);
                    return null;
                });
        invalid(
                () ->
                        reset.reset(
                                changed,
                                g.resetToken(),
                                "new-password",
                                "new-password",
                                "192.0.2.1"));
        assertTrue(
                encoder.matches(
                        "old-password", users.findById(id).orElseThrow().getPasswordHash()));
    }

    @Test
    void staleProfileWriterCannotRestorePasswordOrCredentialVersion() throws Exception {
        var g = grant();
        var loaded = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var update =
                    pool.submit(
                            () ->
                                    tx(
                                            () -> {
                                                var stale = users.findById(id).orElseThrow();
                                                loaded.countDown();
                                                try {
                                                    if (!release.await(10, TimeUnit.SECONDS))
                                                        throw new IllegalStateException(
                                                                "Barrier timeout");
                                                } catch (InterruptedException ex) {
                                                    Thread.currentThread().interrupt();
                                                    throw new IllegalStateException();
                                                }
                                                stale.setEmail("changed" + email);
                                                return null;
                                            }));
            assertTrue(loaded.await(5, TimeUnit.SECONDS));
            complete(g.resetToken());
            release.countDown();
            update.get(15, TimeUnit.SECONDS);
            var current = users.findById(id).orElseThrow();
            assertEquals(1, current.getCredentialVersion());
            assertTrue(encoder.matches("new-password", current.getPasswordHash()));
        } finally {
            release.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void staleChangePasswordCallerCannotReuseCredentialsFromBeforeReset() throws Exception {
        var g = grant();
        var loaded = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var change =
                    pool.submit(
                            () ->
                                    assertThrows(
                                            IllegalArgumentException.class,
                                            () ->
                                                    tx(
                                                            () -> {
                                                                var stale =
                                                                        users.findById(id)
                                                                                .orElseThrow();
                                                                loaded.countDown();
                                                                try {
                                                                    if (!release.await(
                                                                            10, TimeUnit.SECONDS))
                                                                        throw new IllegalStateException(
                                                                                "Barrier timeout");
                                                                } catch (InterruptedException ex) {
                                                                    Thread.currentThread()
                                                                            .interrupt();
                                                                    throw new IllegalStateException();
                                                                }
                                                                var input =
                                                                        new ChangePasswordRequest();
                                                                input.setOldPassword(
                                                                        "old-password");
                                                                input.setNewPassword(
                                                                        "other-password");
                                                                input.setConfirmPassword(
                                                                        "other-password");
                                                                userService.changePassword(
                                                                        stale.getUsername(), input);
                                                                return null;
                                                            })));
            assertTrue(loaded.await(5, TimeUnit.SECONDS));
            complete(g.resetToken());
            release.countDown();
            change.get(15, TimeUnit.SECONDS);
            assertEquals(1, users.findById(id).orElseThrow().getCredentialVersion());
            assertNotNull(login("new-password"));
        } finally {
            release.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void changePasswordAndResetCannotBothUseTheOldCredentials() throws Exception {
        var g = grant();
        var ready = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        String username = users.findById(id).orElseThrow().getUsername();
        try {
            var resetAttempt =
                    pool.submit(
                            () -> {
                                ready.await();
                                try {
                                    complete(g.resetToken());
                                    return true;
                                } catch (PasswordResetFault ex) {
                                    assertEquals(400, ex.getStatus());
                                    return false;
                                }
                            });
            var changeAttempt =
                    pool.submit(
                            () -> {
                                ready.await();
                                var change = new ChangePasswordRequest();
                                change.setOldPassword("old-password");
                                change.setNewPassword("other-password");
                                change.setConfirmPassword("other-password");
                                try {
                                    userService.changePassword(username, change);
                                    return true;
                                } catch (IllegalArgumentException ex) {
                                    return false;
                                }
                            });
            ready.countDown();
            assertNotEquals(
                    resetAttempt.get(15, TimeUnit.SECONDS),
                    changeAttempt.get(15, TimeUnit.SECONDS));
            var current = users.findById(id).orElseThrow();
            assertEquals(1, current.getCredentialVersion());
            assertFalse(encoder.matches("old-password", current.getPasswordHash()));
        } finally {
            ready.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    List<Boolean> race(Callable<Boolean> action) throws Exception {
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a =
                    pool.submit(
                            () -> {
                                start.await();
                                return action.call();
                            });
            var b =
                    pool.submit(
                            () -> {
                                start.await();
                                return action.call();
                            });
            start.countDown();
            return List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void concurrentVerificationProducesOneGrant() throws Exception {
        request();
        assertEquals(
                1,
                race(
                                () -> {
                                    try {
                                        reset.verify(
                                                email,
                                                challenge().getNonce(),
                                                code.get(),
                                                "192.0.2.1");
                                        return true;
                                    } catch (PasswordResetFault ex) {
                                        assertEquals(400, ex.getStatus());
                                        return false;
                                    }
                                })
                        .stream()
                        .filter(Boolean::booleanValue)
                        .count());
    }

    @Test
    void concurrentResetIncrementsVersionExactlyOnce() throws Exception {
        var g = grant();
        assertEquals(
                1,
                race(
                                () -> {
                                    try {
                                        complete(g.resetToken());
                                        return true;
                                    } catch (PasswordResetFault ex) {
                                        assertEquals(400, ex.getStatus());
                                        return false;
                                    }
                                })
                        .stream()
                        .filter(Boolean::booleanValue)
                        .count());
        assertEquals(1, users.findById(id).orElseThrow().getCredentialVersion());
        assertNotNull(login("new-password"));
    }

    @Test
    void concurrentFirstRequestCannotBypassCooldown() throws Exception {
        race(
                () -> {
                    request();
                    return true;
                });
        verify(mail, times(1)).sendText(anyString(), anyString(), anyString());
        assertEquals(1, challenges.count());
    }

    @Test
    void missingDedicatedSecretFailsClosedWithoutMail() {
        assertEquals(
                503,
                assertThrows(
                                PasswordResetFault.class,
                                () -> new PasswordResetCrypto("", true).requireReady())
                        .getStatus());
        assertEquals(
                503,
                assertThrows(
                                PasswordResetFault.class,
                                () -> new PasswordResetCrypto("invalid", false).requireReady())
                        .getStatus());
        verifyNoInteractions(mail);
    }

    Long linkGoogle() {
        return tx(
                () -> {
                    var provider = new UserAuthProvider();
                    provider.setUser(users.findById(id).orElseThrow());
                    provider.setProvider("GOOGLE");
                    provider.setProviderSubject("reset-fixture-" + id);
                    return providers.saveAndFlush(provider).getId();
                });
    }

    @Test
    void linkedGoogleAndLocalAccountKeepsProviderAndRevokesItsOldSession() {
        Long providerId = linkGoogle();
        var before = details.loadUserByUsername(users.findById(id).orElseThrow().getUsername());
        String oldProviderSession = jwt.generateToken(before, id, email);
        var g = grant();
        complete(g.resetToken());
        assertEquals(
                providerId, providers.findByUser_IdAndProvider(id, "GOOGLE").orElseThrow().getId());
        assertFalse(
                jwt.isTokenValid(
                        oldProviderSession, details.loadUserByUsername(before.getUsername())));
        assertNotNull(login("new-password"));
    }

    @Test
    void googleOnlyProviderCannotAcquireLocalPasswordThroughReset() {
        Long providerId = linkGoogle();
        tx(
                () -> {
                    users.findById(id).orElseThrow().setPasswordHash(null);
                    return null;
                });
        var response = reset.request(email, "192.0.2.1");
        assertEquals(PasswordResetService.GENERIC, response.message());
        assertEquals(300, response.expiresInSeconds());
        assertEquals(60, response.resendAfterSeconds());
        invalid(() -> reset.verify(email, response.challengeId(), "123456", "192.0.2.1"));
        invalid(() -> complete("A".repeat(43)));
        assertNull(users.findById(id).orElseThrow().getPasswordHash());
        assertEquals(0, challenges.count());
        assertEquals(
                providerId, providers.findByUser_IdAndProvider(id, "GOOGLE").orElseThrow().getId());
        verifyNoInteractions(mail);
    }

    @Test
    void disablingLocalAccountAfterVerificationPreventsResetAndPreservesPassword() {
        var g = grant();
        tx(
                () -> {
                    users.findById(id).orElseThrow().setStatus(UserStatus.INACTIVE);
                    return null;
                });
        invalid(() -> complete(g.resetToken()));
        var user = users.findById(id).orElseThrow();
        assertEquals(0, user.getCredentialVersion());
        assertTrue(encoder.matches("old-password", user.getPasswordHash()));
        assertEquals(PasswordResetService.GENERIC, reset.request(email, "192.0.2.2").message());
        verify(mail, times(1)).sendText(anyString(), anyString(), anyString());
    }

    @Test
    void otpAndGrantAreValidOneMicrosecondBeforeTheirOwnDeadlines() {
        request();
        clock.time.set(challenge().getExpiresAt().minusNanos(1000));
        var g = reset.verify(email, challenge().getNonce(), code.get(), "192.0.2.1");
        clock.time.set(challenge().getGrantExpiresAt().minusNanos(1000));
        complete(g.resetToken());
        assertEquals(1, users.findById(id).orElseThrow().getCredentialVersion());
    }

    @Test
    void unchangedPasswordFailureLeavesGrantAvailableForAValidPassword() {
        var g = grant();
        invalid(
                () ->
                        reset.reset(
                                email,
                                g.resetToken(),
                                "old-password",
                                "old-password",
                                "192.0.2.1"));
        assertEquals("VERIFIED", challenge().getState());
        assertEquals(0, users.findById(id).orElseThrow().getCredentialVersion());
        complete(g.resetToken());
        assertEquals("CONSUMED", challenge().getState());
    }

    @Test
    void staleOtpNonceDoesNotConsumeAttemptsOfTheNewChallenge() {
        request();
        String nonce = challenge().getNonce(), oldCode = code.get();
        clock.time.set(clock.instant().plusSeconds(60));
        request();
        invalid(() -> reset.verify(email, nonce, oldCode, "192.0.2.1"));
        assertEquals(0, challenge().getAttempts());
        assertNotNull(reset.verify(email, challenge().getNonce(), code.get(), "192.0.2.1"));
    }
}
