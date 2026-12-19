package com.sporthub.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

@EnabledIfSystemProperty(named = "sporthub.migration.prepare", matches = "true")
class MigrationPrepareMysqlTest {
    @Test
    void prepareFreshAndVerifiedLegacyClone() throws Exception {
        MigrationRehearsal.main(new String[0]);
    }
}
