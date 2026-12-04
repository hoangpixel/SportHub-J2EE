package com.sporthubrank.acceptance;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

@EnabledIfSystemProperty(
        named = "sporthub.v12.manual.consent",
        matches = V12ManualMysqlSupport.CONSENT)
class V12ManualMysqlOperationTest {
    @Test
    void explicitOperation() throws Exception {
        var secrets = new ArrayList<String>();
        var logs = V12ManualMysqlAcceptanceTest.silence();
        try {
            var a = V12ManualMysqlSupport.approval(System.getProperties());
            var sources = V12MysqlSupport.sources();
            V12ManualMysqlSupport.execute(a, sources, secrets);
        } catch (Throwable error) {
            throw V12MysqlSupport.diagnostic("MANUAL_OPERATION", error, secrets);
        } finally {
            logs.forEach(ch.qos.logback.classic.Logger::setLevel);
        }
    }
}
