package com.sporthub.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Separate opt-in: creates fresh/clone schemas and writes private session/metadata files under target/p0. */
@EnabledIfSystemProperty(named="sporthub.migration.prepare", matches="true")
class MigrationPrepareMysqlTest {
    @Test void prepareFreshAndVerifiedLegacyClone() throws Exception {
        MigrationRehearsal.main(new String[0]);
    }
}
