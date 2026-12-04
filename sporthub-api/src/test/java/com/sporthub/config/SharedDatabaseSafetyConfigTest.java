package com.sporthub.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class SharedDatabaseSafetyConfigTest {
    private MockEnvironment mysqlTest(String url) {
        return shared().withProperty("spring.datasource.url", url)
                .withProperty("sporthub.payment.mock-enabled", "true")
                .withProperty("sporthub.mysql-test.enabled", "true")
                .withProperty("sporthub.mysql-test.schema", "sporthub_j2ee_test_guard");
    }

    @Test
    void mysqlMockRequiresExplicitMatchingLocalTestSchema() {
        String url =
                "jdbc:mysql://127.0.0.1:3306/sporthub_j2ee_test_guard?useSSL=false&serverTimezone=Asia/Ho_Chi_Minh";
        assertDoesNotThrow(() -> SharedDatabaseSafetyConfig.validate(mysqlTest(url)));
        assertThrows(
                IllegalStateException.class,
                () ->
                        SharedDatabaseSafetyConfig.validate(
                                mysqlTest(url)
                                        .withProperty("sporthub.mysql-test.enabled", "false")));
        assertThrows(
                IllegalStateException.class,
                () ->
                        SharedDatabaseSafetyConfig.validate(
                                mysqlTest(url)
                                        .withProperty("sporthub.mysql-test.schema", "shared")));
        assertThrows(
                IllegalStateException.class,
                () ->
                        SharedDatabaseSafetyConfig.validate(
                                mysqlTest(url)
                                        .withProperty("spring.jpa.hibernate.ddl-auto", "update")));
        for (String invalid :
                new String[] {
                    "jdbc:mysql://localhost:3306/shared",
                    "jdbc:mysql://remote:3306/sporthub_j2ee_test_guard",
                    "jdbc:mysql://localhost:3306/sporthub_j2ee_test_other",
                    "jdbc:mysql://localhost:3306/sporthub_j2ee_test_guard?sessionVariables=sql_mode=ANSI",
                    "jdbc:mysql://localhost:3306/sporthub_j2ee_test_guard?databaseTerm=SCHEMA",
                    "jdbc:mysql://localhost:3306/sporthub_j2ee_test_guard?useSSL=false&useSSL=false",
                    "jdbc:mysql://localhost:3306/sporthub_j2ee_test_guard?allowLoadLocalInfile=true",
                    "jdbc:mysql://localhost:3306/sporthub_j2ee_test_guard%2fshared"
                }) {
            assertThrows(
                    IllegalStateException.class,
                    () -> SharedDatabaseSafetyConfig.validate(mysqlTest(invalid)));
        }
    }

    private MockEnvironment shared() {
        return new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:mysql://localhost:3306/shared")
                .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("spring.sql.init.mode", "never")
                .withProperty("spring.flyway.enabled", "false")
                .withProperty("spring.liquibase.enabled", "false");
    }

    @Test
    void migrationRequiresExplicitProfileOptInAndExactIdentity() {
        var env =
                shared().withProperty("spring.flyway.enabled", "true")
                        .withProperty("sporthub.migration.enabled", "true")
                        .withProperty("sporthub.migration.schema", "shared")
                        .withProperty(
                                "sporthub.migration.server-uuid",
                                "11111111-1111-1111-1111-111111111111");
        assertThrows(IllegalStateException.class, () -> SharedDatabaseSafetyConfig.validate(env));
        env.setActiveProfiles("migrate");
        assertDoesNotThrow(() -> SharedDatabaseSafetyConfig.validate(env));
        env.setProperty("sporthub.migration.schema", "different");
        assertThrows(IllegalStateException.class, () -> SharedDatabaseSafetyConfig.validate(env));
        env.setProperty("sporthub.migration.schema", "shared");
        env.setProperty("sporthub.migration.server-uuid", "");
        assertThrows(IllegalStateException.class, () -> SharedDatabaseSafetyConfig.validate(env));
    }

    @Test
    void sharedDatabaseIsValidatedWithoutConnecting() {
        assertDoesNotThrow(() -> SharedDatabaseSafetyConfig.validate(shared()));
    }

    @Test
    void schemaWritingOverridesAreRejected() {
        for (String action : new String[] {"update", "create", "create-drop", "drop"}) {
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            SharedDatabaseSafetyConfig.validate(
                                    shared().withProperty(
                                                    "spring.jpa.hibernate.ddl-auto", action)));
        }
        assertThrows(
                IllegalStateException.class,
                () ->
                        SharedDatabaseSafetyConfig.validate(
                                shared().withProperty(
                                                "spring.jpa.properties.jakarta.persistence.schema-generation.database.action",
                                                "drop-and-create")));
    }

    @Test
    void sharedDatabaseRejectsSeedPaymentMockAndSqlInitialization() {
        for (String key :
                new String[] {
                    "sporthub.seed.enabled",
                    "sporthub.payment.mock-enabled",
                    "spring.flyway.enabled",
                    "spring.liquibase.enabled"
                }) {
            assertThrows(
                    IllegalStateException.class,
                    () -> SharedDatabaseSafetyConfig.validate(shared().withProperty(key, "true")));
        }
        assertThrows(
                IllegalStateException.class,
                () ->
                        SharedDatabaseSafetyConfig.validate(
                                shared().withProperty("spring.sql.init.mode", "always")));
    }

    @Test
    void hiddenDatasourceOverrideIsRejectedEvenForH2() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        SharedDatabaseSafetyConfig.validate(
                                shared().withProperty(
                                                "spring.datasource.url", "jdbc:h2:mem:isolated")
                                        .withProperty(
                                                "spring.datasource.hikari.jdbc-url",
                                                "jdbc:mysql://localhost:3306/shared")));
    }

    @Test
    void onlyIsolatedMemoryAllowsTestSchemaAndMock() {
        assertDoesNotThrow(
                () ->
                        SharedDatabaseSafetyConfig.validate(
                                new MockEnvironment()
                                        .withProperty(
                                                "spring.datasource.url", "jdbc:h2:mem:isolated")
                                        .withProperty(
                                                "spring.jpa.hibernate.ddl-auto", "create-drop")
                                        .withProperty("sporthub.payment.mock-enabled", "true")));
        assertThrows(
                IllegalStateException.class,
                () ->
                        SharedDatabaseSafetyConfig.validate(
                                shared().withProperty(
                                                "spring.datasource.url",
                                                "jdbc:h2:mem:isolated;INIT=RUNSCRIPT FROM 'unsafe.sql'")
                                        .withProperty("spring.jpa.hibernate.ddl-auto", "create")));
    }
}
