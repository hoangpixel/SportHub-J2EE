package com.sporthub.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "sporthub.mysql-test.session", matches = ".*(?:p0|parity)/.*")
@ActiveProfiles("migrate")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class MigrationStartupMysqlTest {
    @Autowired Flyway flyway;
    @Autowired jakarta.persistence.EntityManagerFactory entities;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        MysqlTestEnvironment.verifiedProperties()
                .forEach((key, value) -> registry.add(key, () -> value));
        var session =
                new ObjectMapper()
                        .readTree(
                                Path.of(System.getProperty("sporthub.mysql-test.session"))
                                        .toFile());
        registry.add("spring.flyway.enabled", () -> true);
        if (System.getProperty("sporthub.mysql-test.session").contains("parity/"))
            registry.add("sporthub.booking.parity-migration", () -> true);
        registry.add("sporthub.migration.enabled", () -> true);
        registry.add("sporthub.migration.schema", () -> session.path("schema").asText());
        registry.add("sporthub.migration.server-uuid", () -> session.path("serverUuid").asText());
    }

    @Test
    void restartValidatesBothMigrationHistoryAndAllMappedEntities() {
        assertTrue(entities.isOpen());
        assertEquals(
                System.getProperty("sporthub.mysql-test.session").contains("parity/") ? "14" : "7",
                flyway.info().current().getVersion().toString());
        assertDoesNotThrow(flyway::validate);
        assertEquals(0, flyway.info().pending().length);
    }
}
