package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;

import com.sporthub.config.PasswordConfig;
import com.sporthub.dto.request.ChangePasswordRequest;
import com.sporthub.entity.User;
import com.sporthub.repository.UserRepository;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.*;

@DataJpaTest(
        properties = {
            "spring.jpa.hibernate.ddl-auto=create-drop",
            "spring.jpa.show-sql=false",
            "logging.level.root=WARN",
            "logging.level.org.hibernate.SQL=OFF"
        },
        showSql = false)
@Import({UserService.class, PasswordConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class UserPasswordConcurrencyTest {
    @Autowired UserService service;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @MockBean AccountRankInitialization rankInitialization;
    @MockBean AzureBlobStorageService storage;

    @Test
    void onlyOneInitialPasswordSetupCanSucceed() throws Exception {
        User user = new User();
        user.setUsername("google" + UUID.randomUUID().toString().replace("-", ""));
        user.setEmail(user.getUsername() + "@example.invalid");
        users.saveAndFlush(user);
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            List<Future<String>> attempts = new ArrayList<>();
            for (String value : List.of("FirstAttempt123!", "SecondAttempt123!"))
                attempts.add(
                        pool.submit(
                                () -> {
                                    var r = new ChangePasswordRequest();
                                    r.setNewPassword(value);
                                    r.setConfirmPassword(value);
                                    start.await();
                                    try {
                                        service.changePassword(user.getUsername(), r);
                                        return value;
                                    } catch (IllegalArgumentException e) {
                                        assertEquals(
                                                "Vui lòng nhập mật khẩu hiện tại", e.getMessage());
                                        return null;
                                    }
                                }));
            start.countDown();
            List<String> winners = new ArrayList<>();
            for (var result : attempts) {
                var value = result.get(15, TimeUnit.SECONDS);
                if (value != null) winners.add(value);
            }
            assertEquals(1, winners.size());
            assertTrue(
                    encoder.matches(
                            winners.get(0),
                            users.findById(user.getId()).orElseThrow().getPasswordHash()));
        } finally {
            pool.shutdownNow();
        }
    }
}
