package com.sporthub.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.constant.Permissions;
import com.sporthub.entity.*;
import jakarta.persistence.EntityManager;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfSystemProperty(named = "sporthub.booking.private-runtime-setup", matches = "true")
class BookingPrivateRuntimeSetupTest {
    private static final String JWT =
            Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(48));

    @DynamicPropertySource
    static void mysql(DynamicPropertyRegistry registry) throws Exception {
        MysqlTestEnvironment.verifiedProperties().forEach((k, v) -> registry.add(k, () -> v));
        registry.add("jwt.secret", () -> JWT);
        registry.add("sporthub.payment.mock-enabled", () -> false);
    }

    @Autowired ApplicationContext context;
    @Autowired EntityManager manager;
    @Autowired PlatformTransactionManager transactions;
    @Autowired PasswordEncoder encoder;

    @Test
    void prepareOnlyOwnedFixturesAndPrivateCredentialsForNormalRuntime() throws Exception {
        var properties = MysqlTestEnvironment.verifiedProperties();
        String url = (String) properties.get("spring.datasource.url");
        assertTrue(url.startsWith("jdbc:mysql://localhost:13308/sporthub_j2ee_test_parity_fresh_"));
        var now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        var fixture = J2eeBookingFixtures.create(context, now);
        String password = UUID.randomUUID().toString() + UUID.randomUUID();
        var users =
                new TransactionTemplate(transactions)
                        .execute(
                                tx -> {
                                    var result = new LinkedHashMap<String, String>();
                                    String adminName =
                                            manager.find(User.class, fixture.bookerId())
                                                    .getUsername()
                                                    .replace("booker-", "admin-");
                                    Long adminId =
                                            manager.createQuery(
                                                            "select u.id from User u where u.username=:name",
                                                            Long.class)
                                                    .setParameter("name", adminName)
                                                    .getSingleResult();
                                    for (var pair :
                                            Map.of(
                                                            "customer",
                                                            fixture.bookerId(),
                                                            "owner",
                                                            fixture.ownerId(),
                                                            "admin",
                                                            adminId)
                                                    .entrySet()) {
                                        var user = manager.find(User.class, pair.getValue());
                                        user.setPasswordHash(encoder.encode(password));
                                        result.put(pair.getKey(), user.getUsername());
                                    }
                                    var admin =
                                            manager.createQuery(
                                                            "select r from Role r where r.name='ADMIN'",
                                                            Role.class)
                                                    .getSingleResult();
                                    for (String code : Permissions.CATALOG) {
                                        var found =
                                                manager.createQuery(
                                                                "select p from Permission p where p.code=:code",
                                                                Permission.class)
                                                        .setParameter("code", code)
                                                        .getResultList();
                                        var permission =
                                                found.isEmpty()
                                                        ? new Permission()
                                                        : found.getFirst();
                                        if (found.isEmpty()) {
                                            permission.setCode(code);
                                            manager.persist(permission);
                                            manager.flush();
                                        }
                                        var key =
                                                new RolePermissionId(
                                                        admin.getId(), permission.getId());
                                        if (manager.find(RolePermission.class, key) == null) {
                                            var grant = new RolePermission();
                                            grant.setId(key);
                                            grant.setRole(admin);
                                            grant.setPermission(permission);
                                            manager.persist(grant);
                                        }
                                    }
                                    return result;
                                });
        long reviewBooking = J2eeBookingFixtures.completedReviewBooking(context, fixture, now);
        Path folder = Path.of("../.audit-local/booking-final");
        Files.createDirectories(folder);
        var runtime = new Properties();
        runtime.setProperty("DB_URL", url);
        runtime.setProperty(
                "DB_USERNAME", String.valueOf(properties.get("spring.datasource.username")));
        runtime.setProperty(
                "DB_PASSWORD", String.valueOf(properties.get("spring.datasource.password")));
        runtime.setProperty("JWT_SECRET", JWT);
        try (var writer = Files.newBufferedWriter(folder.resolve("runtime.properties"))) {
            runtime.store(writer, "Private sandbox only; never commit");
        }
        var evidence = new LinkedHashMap<String, Object>();
        evidence.put("users", users);
        evidence.put("password", password);
        evidence.put("courtId", fixture.courtId());
        evidence.put("venueId", fixture.venueId());
        evidence.put("slotId", fixture.slotId());
        evidence.put("date", fixture.date().toString());
        evidence.put("reviewBookingId", reviewBooking);
        new ObjectMapper().writeValue(folder.resolve("runtime-fixture.json").toFile(), evidence);
        System.out.println(
                "PRIVATE_RUNTIME_FIXTURE_READY files=../.audit-local/booking-final financialFixture=MOCK_TEST_ONLY revenueExcluded=true");
    }
}
