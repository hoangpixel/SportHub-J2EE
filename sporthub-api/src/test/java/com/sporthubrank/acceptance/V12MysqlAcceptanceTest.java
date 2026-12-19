package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.V12MysqlSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.config.*;
import com.sporthub.domain.tournament.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.service.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.extension.*;
import org.junit.jupiter.api.parallel.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.context.SecurityContextHolder;
import org.testcontainers.containers.MySQLContainer;

@Tag("v12-mysql-live")
@EnabledIfSystemProperty(named = PROPERTY, matches = CONSENT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class V12MysqlAcceptanceTest extends V12MysqlCases {
    MySQLContainer<?> mysql;
    Target target;
    BoundDataSource root, migrator;
    final Map<ch.qos.logback.classic.Logger, ch.qos.logback.classic.Level> levels = new HashMap<>();

    @Override
    void verifyBoundary() {
        consent();
        target.check();
    }

    @BeforeAll
    void install() throws Exception {
        sources = sources();
        consent();
        for (String name :
                List.of(
                        "org.flywaydb",
                        "org.hibernate",
                        "org.springframework.jdbc",
                        "com.mysql",
                        "org.testcontainers",
                        "tc.mysql:8.0.46")) {
            var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(name);
            levels.put(logger, logger.getLevel());
            logger.setLevel(ch.qos.logback.classic.Level.OFF);
        }
        String phase = "CONTAINER";
        try {
            mysql = container();
            require(
                    Set.of("localhost", "127.0.0.1").contains(mysql.getHost()),
                    "V12_LOCAL_DOCKER_HOST_REQUIRED_BEFORE_START");
            secrets.add(mysql.getPassword());
            mysql.start();
            target = new Target(mysql);
            phase = "TARGET";
            root = new BoundDataSource(target, Identity.ROOT, mysql.getPassword());
            assertEquals(
                    0,
                    number(
                            root,
                            "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()"));
            assertEquals(
                    0,
                    number(
                            root,
                            "SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()"));
            assertEquals(
                    0,
                    number(
                            root,
                            "SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA=DATABASE()"));
            assertEquals(
                    0,
                    number(
                            root,
                            "SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA=DATABASE()"));
            var charset =
                    rows(
                            root,
                            "SELECT DEFAULT_CHARACTER_SET_NAME AS charset,DEFAULT_COLLATION_NAME AS collation FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=DATABASE()");
            assertEquals(1, charset.size());
            assertEquals("utf8mb4", charset.getFirst().get("charset"));
            assertEquals("utf8mb4_0900_ai_ci", charset.getFirst().get("collation"));
            String mp = UUID.randomUUID().toString().replace("-", ""),
                    rp = UUID.randomUUID().toString().replace("-", "");
            secrets.addAll(List.of(mp, rp));
            phase = "GRANTS";
            provision(root, mp, rp);
            migrator = new BoundDataSource(target, Identity.MIGRATOR, mp);
            runtime = new BoundDataSource(target, Identity.RUNTIME, rp);
            var attempt = new Attempts();
            phase = "INSTALL_V11";
            attempt.execute(
                    11,
                    () -> {
                        var f = flyway(migrator, sources, 11);
                        assertEquals(11, f.migrate().migrationsExecuted);
                        f.validate();
                        verifyInstalled(migrator, sources, 11);
                    });
            before = List.copyOf(history(migrator));
            phase = "FORWARD_V12";
            attempt.execute(
                    12,
                    () -> {
                        verifyInstalled(migrator, sources, 11);
                        var f = flyway(migrator, sources, 12);
                        assertEquals(1, f.migrate().migrationsExecuted);
                        f.validate();
                        verifyInstalled(migrator, sources, 12);
                    });
            assertEquals(before, history(migrator).subList(0, 11));
            root.retired = true;
            migrator.retired = true;
            phase = "VERIFIED_SHARED_UNIT";
            unit = new V12MysqlUnit(runtime);
        } catch (Throwable error) {
            failed.set(true);
            var safe =
                    diagnostic(
                            phase + "_VERSION_" + (target == null ? "NONE" : target.lastVersion),
                            error,
                            secrets);
            try {
                close();
            } catch (Throwable cleanup) {
                safe.addSuppressed(diagnostic("TEARDOWN", cleanup, secrets));
            }
            throw safe;
        }
    }

    @AfterAll
    void close() {
        try {
            dispose();
        } catch (Throwable error) {
            throw diagnostic("TEARDOWN", error, secrets);
        }
    }

    void dispose() {
        try {
            if (unit != null) {
                unit.close();
                unit = null;
            }
        } finally {
            for (var ds : Arrays.asList(root, migrator, runtime)) if (ds != null) ds.retired = true;
            try {
                cleanup(mysql, target);
            } finally {
                mysql = null;
                target = null;
                levels.forEach(ch.qos.logback.classic.Logger::setLevel);
            }
        }
    }
}
