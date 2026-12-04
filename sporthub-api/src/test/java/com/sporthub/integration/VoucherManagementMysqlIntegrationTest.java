package com.sporthub.integration;

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@EnabledIfSystemProperty(named = "sporthub.mysql-test.run", matches = "true")
class VoucherManagementMysqlIntegrationTest extends VoucherManagementHttpIntegrationTest {
    @DynamicPropertySource
    static void mysql(DynamicPropertyRegistry registry) throws Exception {
        MysqlTestEnvironment.verifiedProperties()
                .forEach((key, value) -> registry.add(key, () -> value));
    }
}
