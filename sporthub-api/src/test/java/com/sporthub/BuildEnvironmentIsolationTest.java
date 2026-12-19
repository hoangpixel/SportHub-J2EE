package com.sporthub;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BuildEnvironmentIsolationTest {
    @Test
    void applicationEnvironmentDoesNotLeakIntoMavenTestRuntime() {
        for (String key :
                new String[] {
                    "DB_URL",
                    "DB_USERNAME",
                    "DB_PASSWORD",
                    "JWT_SECRET",
                    "DB_AUTO_MIGRATE_V11",
                    "DB_AUTO_MIGRATE_V13",
                    "LOCAL_V11_WORKFLOW_ENABLED",
                    "LOCAL_V12_STARTUP_TEST",
                    "DEMO_ACCOUNTS_ENABLED",
                    "DEVELOPMENT_DEMO_SHARED_PASSWORD",
                    "SPRING_APPLICATION_JSON",
                    "SPRING_DATASOURCE_URL",
                    "SPRING_DATASOURCE_USERNAME",
                    "SPRING_DATASOURCE_PASSWORD"
                }) assertNull(System.getenv(key), "Test isolation must exclude " + key);
        assertEquals("false", System.getProperty("spring.flyway.enabled"));
    }
}
