package com.sporthub.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class BookingParityMigrationTest {
    MockEnvironment env() {
        var env = new MockEnvironment().withProperty("sporthub.migration.enabled","true")
                .withProperty("sporthub.migration.schema","sporthub_j2ee_test_parity_example")
                .withProperty("spring.datasource.url","jdbc:mysql://localhost:3306/sporthub_j2ee_test_parity_example")
                .withProperty("spring.jpa.hibernate.ddl-auto","validate");
        env.setActiveProfiles("migrate"); return env;
    }
    @Test void sharedTargetsAndConflictingModesRejectBeforeDatabaseAccess() {
        assertDoesNotThrow(()->BookingParityMigration.configured(env()));
        assertThrows(IllegalStateException.class,()->BookingParityMigration.configured(env().withProperty("sporthub.migration.schema","sporthub_j2ee")));
        assertThrows(IllegalStateException.class,()->BookingParityMigration.configured(env().withProperty("DB_AUTO_MIGRATE_V13","true")));
        assertThrows(IllegalStateException.class,()->BookingParityMigration.configured(env().withProperty("sporthub.seed.enabled","true")));
        assertThrows(IllegalStateException.class,()->BookingParityMigration.configured(env().withProperty("spring.datasource.url","jdbc:mysql://remote:3306/sporthub_j2ee_test_parity_example")));
    }
}
