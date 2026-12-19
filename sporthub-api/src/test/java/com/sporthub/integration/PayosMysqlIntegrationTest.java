package com.sporthub.integration;

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.test.context.*;

@EnabledIfSystemProperty(named = "sporthub.mysql-test.run", matches = "true")
class PayosMysqlIntegrationTest extends PayosHttpIntegrationTest {
    @DynamicPropertySource
    static void mysql(DynamicPropertyRegistry registry) throws Exception {
        MysqlTestEnvironment.verifiedProperties().forEach((k, v) -> registry.add(k, () -> v));
    }
}
