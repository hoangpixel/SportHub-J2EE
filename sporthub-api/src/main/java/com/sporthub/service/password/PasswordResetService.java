package com.sporthub.service.password;

import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.repository.*;
import com.sporthub.service.mail.MailService;
import jakarta.persistence.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

@Service
public class PasswordResetService {
    public static final String GENERIC =
            "Nếu địa chỉ đủ điều kiện, SportHub sẽ gửi mã. Vui lòng kiểm tra cả thư mục Spam.";
    private final UserRepository users;
    private final PasswordResetChallengeRepository challenges;
    private final EntityManager em;
    private final PasswordResetCrypto crypto;
    private final PasswordEncoder encoder;
    private final MailService mail;
    private final Executor executor;
    private final Clock clock;
    private final TransactionTemplate tx;

    public PasswordResetService(
            UserRepository users,
            PasswordResetChallengeRepository challenges,
            EntityManager em,
            PasswordResetCrypto crypto,
            PasswordEncoder encoder,
            MailService mail,
            @Qualifier("passwordResetExecutor") Executor executor,
            ObjectProvider<Clock> clocks,
            PlatformTransactionManager manager) {
        this.users = users;
        this.challenges = challenges;
        this.em = em;
        this.crypto = crypto;
        this.encoder = encoder;
        this.mail = mail;
        this.executor = executor;
        clock = clocks.getIfAvailable(Clock::systemUTC);
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setTimeout(10);
    }

    public record RequestResult(
            String message, int expiresInSeconds, int resendAfterSeconds, String challengeId) {}

    public record Grant(String resetToken, int expiresInSeconds) {
        @Override
        public String toString() {
            return "Grant[REDACTED]";
        }
    }

    private static final class Delivery {
        final Long user;
        final String nonce, to, otp;

        Delivery(Long user, String nonce, String to, String otp) {
            this.user = user;
            this.nonce = nonce;
            this.to = to;
            this.otp = otp;
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private String email(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private boolean eligible(User user) {
        return user != null
                && user.getStatus() == UserStatus.ACTIVE
                && user.getPasswordHash() != null
                && !user.getPasswordHash().isBlank();
    }

    private <T> T transaction(Supplier<T> work) {

        for (int retry = 0; ; retry++)
            try {
                return tx.execute(status -> work.get());
            } catch (DataAccessException | PersistenceException ex) {
                if (retry >= 2) throw new PasswordResetFault(503);
            }
    }

    private List<PasswordResetRateBucket> buckets(String email, String ip) {
        var keys = List.of(crypto.mac("email:" + email), crypto.mac("ip:" + ip));
        var locked = new ArrayList<PasswordResetRateBucket>();
        for (String key : keys.stream().sorted().toList()) {
            locked.add(lockedBucket(key));
        }

        return keys.stream()
                .map(
                        k ->
                                locked.stream()
                                        .filter(b -> b.getBucketKey().equals(k))
                                        .findFirst()
                                        .orElseThrow())
                .toList();
    }

    private PasswordResetRateBucket lockedBucket(String key) {
        var b = em.find(PasswordResetRateBucket.class, key, LockModeType.PESSIMISTIC_WRITE);
        if (b == null) {
            b = new PasswordResetRateBucket();
            b.setBucketKey(key);
            b.setWindowStart(now());
            em.persist(b);
            em.flush();
        } else em.refresh(b, LockModeType.PESSIMISTIC_WRITE);
        if (!now().isBefore(b.getWindowStart().plusSeconds(3600))) {
            b.setWindowStart(now());
            b.setRequestCount(0);
            b.setVerifyCount(0);
            b.setResetCount(0);
        }
        return b;
    }

    private boolean admitAccount(User user) {

        var b = lockedBucket(crypto.mac("account:" + user.getId()));
        if (b.getRequestCount() >= 3
                || b.getNextRequestAt() != null && now().isBefore(b.getNextRequestAt()))
            return false;
        b.setRequestCount(b.getRequestCount() + 1);
        b.setNextRequestAt(now().plusSeconds(60));
        return true;
    }

    private boolean admit(List<PasswordResetRateBucket> buckets, String action) {
        var a = buckets.get(0);
        var b = buckets.get(1);
        boolean allowed =
                switch (action) {
                    case "request" ->
                            a.getRequestCount() < 3
                                    && b.getRequestCount() < 10
                                    && (a.getNextRequestAt() == null
                                            || !now().isBefore(a.getNextRequestAt()));
                    case "verify" -> a.getVerifyCount() < 15 && b.getVerifyCount() < 50;
                    default -> a.getResetCount() < 10 && b.getResetCount() < 30;
                };
        if (allowed)
            for (var bucket : buckets)
                switch (action) {
                    case "request" -> {
                        bucket.setRequestCount(bucket.getRequestCount() + 1);
                        if (bucket == a) bucket.setNextRequestAt(now().plusSeconds(60));
                    }
                    case "verify" -> bucket.setVerifyCount(bucket.getVerifyCount() + 1);
                    default -> bucket.setResetCount(bucket.getResetCount() + 1);
                }
        ;
        return allowed;
    }

    private User lockedUser(String email) {
        var found = users.findByEmailIgnoreCase(email);
        if (found.isEmpty()) return null;
        var user = users.findLockedById(found.get().getId()).orElse(null);
        if (user != null) em.refresh(user, LockModeType.PESSIMISTIC_WRITE);
        return user != null && user.getEmail().equalsIgnoreCase(email) ? user : null;
    }

    private void revoke(PasswordResetChallenge c) {
        c.setState("REVOKED");
        c.setRevokedAt(now());
        c.setOtpMac(null);
        c.setGrantHash(null);
    }

    public RequestResult request(String address, String ip) {
        crypto.requireReady();
        String email = email(address);
        String requestNonce = UUID.randomUUID().toString();
        Delivery delivery =
                transaction(
                        () -> {
                            if (!admit(buckets(email, ip), "request")) return null;
                            var user = lockedUser(email);
                            if (!eligible(user) || !admitAccount(user)) return null;
                            var c =
                                    challenges
                                            .findByUser_Id(user.getId())
                                            .orElseGet(PasswordResetChallenge::new);
                            String otp = crypto.otp(), nonce = requestNonce;
                            c.setUser(user);
                            c.setNonce(nonce);
                            c.setOtpMac(
                                    crypto.mac("otp:" + user.getId() + ":" + nonce + ":" + otp));
                            c.setEmailMac(crypto.mac("destination:" + email(user.getEmail())));
                            c.setGrantHash(null);
                            c.setGrantExpiresAt(null);
                            c.setAttempts(0);
                            c.setCreatedAt(now());
                            c.setExpiresAt(now().plusSeconds(300));
                            c.setConsumedAt(null);
                            c.setRevokedAt(null);
                            c.setState("PENDING");
                            c.setCredentialVersion(user.getCredentialVersion());
                            challenges.saveAndFlush(c);
                            return new Delivery(user.getId(), nonce, user.getEmail(), otp);
                        });
        if (delivery != null)
            try {
                executor.execute(() -> deliver(delivery));
            } catch (RuntimeException ex) {
                finishDelivery(delivery, false);
            }

        return new RequestResult(GENERIC, 300, 60, requestNonce);
    }

    private void deliver(Delivery d) {
        boolean current =
                transaction(
                        () -> {
                            var u = users.findLockedById(d.user).orElse(null);
                            if (u == null) return false;
                            var c = challenges.findByUser_Id(d.user).orElse(null);
                            if (c == null
                                    || !d.nonce.equals(c.getNonce())
                                    || !"PENDING".equals(c.getState())) return false;
                            if (!eligible(u)
                                    || u.getCredentialVersion() != c.getCredentialVersion()
                                    || !crypto.equal(
                                            c.getEmailMac(),
                                            crypto.mac("destination:" + email(u.getEmail())))
                                    || !now().isBefore(c.getExpiresAt())) {
                                revoke(c);
                                return false;
                            }
                            return true;
                        });
        if (!current) return;
        boolean sent = false;
        try {
            mail.sendText(
                    d.to,
                    "SportHub - Mã xác thực đặt lại mật khẩu",
                    "SportHub\n\nMã xác thực đặt lại mật khẩu của bạn: "
                            + d.otp
                            + "\nMã có hiệu lực trong 5 phút kể từ lúc yêu cầu. Chỉ mã mới nhất có hiệu lực.\nKhông chia sẻ mã này với bất kỳ ai.\nNếu bạn không yêu cầu đặt lại mật khẩu, hãy bỏ qua thư này.");
            sent = true;
        } catch (RuntimeException ex) {
        }
        finishDelivery(d, sent);
    }

    private void finishDelivery(Delivery d, boolean sent) {
        transaction(
                () -> {
                    if (users.findLockedById(d.user).isEmpty()) return null;
                    var c = challenges.findByUser_Id(d.user).orElse(null);
                    if (c != null
                            && d.nonce.equals(c.getNonce())
                            && "PENDING".equals(c.getState())) {
                        if (sent && now().isBefore(c.getExpiresAt())) c.setState("SENT");
                        else revoke(c);
                    }
                    return null;
                });
    }

    public Grant verify(String address, String challengeId, String otp, String ip) {
        crypto.requireReady();
        String email = email(address);
        Object result =
                transaction(
                        () -> {
                            if (!admit(buckets(email, ip), "verify")) return Integer.valueOf(429);
                            var user = lockedUser(email);
                            if (!eligible(user)) return null;
                            var c = challenges.findByUser_Id(user.getId()).orElse(null);
                            if (c == null
                                    || !Objects.equals(c.getNonce(), challengeId)
                                    || !"SENT".equals(c.getState())
                                    || c.getCredentialVersion() != user.getCredentialVersion()
                                    || !crypto.equal(
                                            c.getEmailMac(),
                                            crypto.mac("destination:" + email(user.getEmail())))
                                    || !now().isBefore(c.getExpiresAt())
                                    || c.getAttempts() >= 5) return null;
                            if (!crypto.equal(
                                    c.getOtpMac(),
                                    crypto.mac(
                                            "otp:"
                                                    + user.getId()
                                                    + ":"
                                                    + c.getNonce()
                                                    + ":"
                                                    + otp))) {
                                c.setAttempts(c.getAttempts() + 1);
                                if (c.getAttempts() >= 5) revoke(c);
                                return null;
                            }
                            String token = crypto.grant();
                            c.setGrantHash(crypto.hash(token));
                            c.setGrantExpiresAt(now().plusSeconds(300));
                            c.setOtpMac(null);
                            c.setState("VERIFIED");
                            return new Grant(token, 300);
                        });
        if (result instanceof Grant grant) return grant;
        throw new PasswordResetFault(result instanceof Integer ? 429 : 400);
    }

    public void reset(
            String address, String token, String password, String confirmation, String ip) {
        crypto.requireReady();
        if (token == null
                || !token.matches("[A-Za-z0-9_-]{43}")
                || password == null
                || password.length() < 8
                || password.length() > 72
                || password.getBytes(StandardCharsets.UTF_8).length > 72
                || !password.equals(confirmation)) throw new PasswordResetFault(400);
        String email = email(address);
        int result =
                transaction(
                        () -> {
                            if (!admit(buckets(email, ip), "reset")) return 429;
                            var user = lockedUser(email);
                            if (!eligible(user)) return 400;
                            var c = challenges.findByUser_Id(user.getId()).orElse(null);
                            if (c == null
                                    || !"VERIFIED".equals(c.getState())
                                    || c.getCredentialVersion() != user.getCredentialVersion()
                                    || !crypto.equal(
                                            c.getEmailMac(),
                                            crypto.mac("destination:" + email(user.getEmail())))
                                    || c.getGrantExpiresAt() == null
                                    || !now().isBefore(c.getGrantExpiresAt())
                                    || !crypto.equal(c.getGrantHash(), crypto.hash(token)))
                                return 400;
                            if (encoder.matches(password, user.getPasswordHash())) return 400;
                            user.setPasswordHash(encoder.encode(password));
                            user.setCredentialVersion(
                                    Math.addExact(user.getCredentialVersion(), 1));
                            c.setState("CONSUMED");
                            c.setConsumedAt(now());
                            c.setOtpMac(null);
                            c.setGrantHash(null);
                            return 200;
                        });
        if (result != 200) throw new PasswordResetFault(result);
    }
}
