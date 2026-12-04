package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.V12MysqlSupport.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.parallel.*;

@Tag("v12-mysql-manual-live")
@EnabledIfSystemProperty(
        named = "sporthub.v12.manual.consent",
        matches = V12ManualMysqlSupport.CONSENT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class V12ManualMysqlAcceptanceTest extends V12MysqlCases {
    V12ManualMysqlSupport.Target target;
    V12ManualMysqlSupport.Journal journal;
    final Map<ch.qos.logback.classic.Logger, ch.qos.logback.classic.Level> logs = new HashMap<>();

    @Override
    void verifyBoundary() {
        target.check();
    }

    @BeforeAll
    void open() throws Exception {
        logs.putAll(silence());
        try {
            var a = V12ManualMysqlSupport.approval(System.getProperties());
            require(
                    a.operation() == V12ManualMysqlSupport.Operation.ACCEPT,
                    "MANUAL_V12_ACCEPT_OPERATION_REQUIRED");
            sources = sources();
            target = new V12ManualMysqlSupport.Target(a);
            runtime = V12ManualMysqlSupport.dataSource(target, Identity.RUNTIME, secrets);
            verifyInstalled(runtime, sources, 12);
            before = List.copyOf(history(runtime).subList(0, 11));
            journal = V12ManualMysqlSupport.journal(a, sources);
            journal.requireDone("upgrade12", V12ManualMysqlSupport.historySeal(runtime, 12));
            journal.begin("accept24");
            unit = new V12MysqlUnit(runtime);
        } catch (Throwable error) {
            failed.set(true);
            var safe = diagnostic("MANUAL_ACCEPT_SETUP", error, secrets);
            try {
                close();
            } catch (Throwable cleanup) {
                safe.addSuppressed(diagnostic("MANUAL_CLOSE", cleanup, secrets));
            }
            throw safe;
        }
    }

    @AfterAll
    void close() throws Exception {
        try {
            if (unit != null) {
                unit.close();
                unit = null;
            }
            if (journal != null && !failed.get() && runtime != null) {
                require(completedCases.get() == 24, "MANUAL_V12_ALL_24_CASES_REQUIRED");
                verifyInstalled(runtime, sources, 12);
                journal.complete("accept24", V12ManualMysqlSupport.historySeal(runtime, 12));
                System.out.println("MANUAL_V12_ACCEPT24_COMPLETED_CHECK_SUREFIRE_COUNTS");
            }
        } catch (Throwable error) {
            throw diagnostic("MANUAL_CLOSE", error, secrets);
        } finally {
            if (runtime != null) runtime.retired = true;
            logs.forEach(ch.qos.logback.classic.Logger::setLevel);
        }
    }

    static Map<ch.qos.logback.classic.Logger, ch.qos.logback.classic.Level> silence() {
        var result = new HashMap<ch.qos.logback.classic.Logger, ch.qos.logback.classic.Level>();
        for (String name :
                List.of("org.flywaydb", "org.hibernate", "org.springframework.jdbc", "com.mysql")) {
            var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(name);
            result.put(logger, logger.getLevel());
            logger.setLevel(ch.qos.logback.classic.Level.OFF);
        }
        return result;
    }
}
