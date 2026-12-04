package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.RankMysqlAcceptanceSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.Modifier;
import java.util.Properties;
import java.util.*;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.util.jar.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.*;
import javax.sql.DataSource;
import com.sporthub.domain.ranking.RankCreationPolicy.Enrollment;
import com.sporthub.domain.ranking.RankCreationPolicy.EnrollmentSource;
import com.sporthubrank.persistence.UserSeasonEnrollmentEntity;
import com.sporthubrank.persistence.RankSeasonEntity;
import com.sporthubrank.persistence.UtcInstantConverter;
import com.mysql.cj.BindValue;
import com.mysql.cj.MysqlType;
import com.mysql.cj.conf.DefaultPropertySet;
import com.mysql.cj.protocol.ServerSession;
import com.mysql.cj.protocol.ServerCapabilities;
import com.mysql.cj.protocol.InternalTimestamp;
import com.mysql.cj.result.SqlTimestampValueFactory;
import com.mysql.cj.protocol.a.LocalDateTimeValueEncoder;
import com.mysql.cj.protocol.a.SqlTimestampValueEncoder;
import com.mysql.cj.protocol.a.AbstractValueEncoder;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.engine.jdbc.connections.spi.ConnectionProvider;
import org.hibernate.mapping.PersistentClass;
import org.hibernate.type.BasicType;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.LocalDateTimeJavaType;
import org.hibernate.type.descriptor.converter.spi.BasicValueConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import org.mockito.ArgumentCaptor;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;

@Isolated("Restores acceptance consent and JVM timezone; never enable another test class")
@Execution(ExecutionMode.SAME_THREAD)
class RankMysqlHarnessSafetyTest {
    @TempDir Path fixtures;

    @Test
    void acceptanceRequiresExactConsentAndHasNoStaticContainerLifecycle() {
        for (String value :
                new String[] {null, "", "true", "APPLY", CONSENT.toLowerCase(), CONSENT + " "})
            assertThrows(IllegalStateException.class, () -> requireConsent(value));
        assertDoesNotThrow(() -> requireConsent(CONSENT));
        var condition =
                RankMysqlPersistenceAcceptanceTest.class.getAnnotation(
                        EnabledIfSystemProperty.class);
        assertNotNull(condition);
        assertEquals(PROPERTY, condition.named());
        assertEquals(CONSENT, condition.matches());
        for (var field : RankMysqlPersistenceAcceptanceTest.class.getDeclaredFields())
            if (field.getType().getName().startsWith("org.testcontainers."))
                assertFalse(Modifier.isStatic(field.getModifiers()));
    }

    @Test
    void exactDraftsAreFullyParsedByPinnedFlywayWithoutDatabase() throws Exception {
        for (String artifact : new String[] {"flyway-core", "flyway-mysql"}) {
            var props = new Properties();
            try (var in =
                    getClass()
                            .getResourceAsStream(
                                    "/META-INF/maven/org.flywaydb/"
                                            + artifact
                                            + "/pom.properties")) {
                assertNotNull(in);
                props.load(in);
            }
            assertEquals("9.22.3", props.getProperty("version"));
        }
        var input = sources();
        assertEquals(9, input.size());
        assertEquals(DRAFTS[0], input.get(4).name());
        assertEquals(DRAFTS[1], input.get(5).name());
        assertEquals(2, input.get(4).statements().size());
        assertEquals(4, input.get(5).statements().size());
        assertEquals(2, input.get(6).statements().size());
        assertEquals(6, input.get(7).statements().size());
        assertEquals(1, input.get(8).statements().size());
        for (var source : input) assertEquals(64, source.sha256().length());
        assertNull(getClass().getResource("/db/migration/" + DRAFTS[0]));
        assertNull(getClass().getResource("/db/migration/" + DRAFTS[1]));
        for (String name : DRAFTS) assertNull(getClass().getResource("/db/migration/" + name));
    }

    @Test
    void rawDraftHashMismatchIsRejectedWithoutUpdatingPins() throws Exception {
        for (var source : sources().subList(4, 9)) {
            requireDraftHash(source.name(), source.bytes());
            byte[] changed = Arrays.copyOf(source.bytes(), source.bytes().length + 1);
            changed[changed.length - 1] = ' ';
            assertThrows(AssertionError.class, () -> requireDraftHash(source.name(), changed));
            byte[] corrupt = source.bytes().clone();
            corrupt[0] ^= 1;
            assertThrows(AssertionError.class, () -> requireDraftHash(source.name(), corrupt));
            assertEquals(2, DRAFT_SHA256.get(source.name()).size());
        }
    }

    @Test
    void runtimeInventorySupportsDirectoriesAndJarsTogether() throws Exception {
        Path directory = fixtures.resolve("classes");
        writeDirectory(directory, List.of(BASE[0], BASE[1]));
        Path jar = fixtures.resolve("migrations.jar");
        writeJar(jar, List.of(BASE[2], BASE[3]));
        try (var loader = loader(directory, jar)) {
            assertEquals(Set.of(BASE), runtimeInventory(loader).keySet());
        }
    }

    @Test
    void runtimeInventoryRejectsUnknownVersionRepeatableMissingAndDuplicateResources()
            throws Exception {
        int index = 0;
        for (String extra :
                List.of(
                        "V5__unknown.sql",
                        "V6__unknown.sql",
                        "V7__future.sql",
                        "R__repeatable.sql",
                        "V1__duplicate_version.sql")) {
            Path directory = fixtures.resolve("extra-" + index++);
            var names = new ArrayList<>(List.of(BASE));
            names.add(extra);
            writeDirectory(directory, names);
            try (var loader = loader(directory)) {
                assertThrows(AssertionError.class, () -> runtimeInventory(loader), extra);
            }
        }
        Path missing = fixtures.resolve("missing");
        writeDirectory(missing, List.of(BASE[0], BASE[1], BASE[2]));
        try (var loader = loader(missing)) {
            assertThrows(AssertionError.class, () -> runtimeInventory(loader));
        }
        Path directory = fixtures.resolve("duplicate");
        writeDirectory(directory, List.of(BASE));
        Path jar = fixtures.resolve("duplicate.jar");
        writeJar(jar, List.of(BASE));
        try (var loader = loader(directory, jar)) {
            assertThrows(AssertionError.class, () -> runtimeInventory(loader));
        }
        var names = new ArrayList<>(List.of(BASE));
        names.add("R__unexpected.sql");
        Path badJar = fixtures.resolve("unexpected.jar");
        writeJar(badJar, names);
        try (var loader = loader(badJar)) {
            assertThrows(AssertionError.class, () -> runtimeInventory(loader));
        }
    }

    @Test
    void combinedInventoryUsesActualFlywayResolverAndRejectsDuplicatesOrUnexpectedSources()
            throws Exception {
        var input = sources();
        assertEquals(9, resolvedInventory(input).size());
        assertThrows(AssertionError.class, () -> resolvedInventory(input.subList(0, 5)));
        for (String wrong :
                List.of(
                        "V5__duplicate_version.sql",
                        "V6__unexpected_source.sql",
                        "R__repeatable.sql",
                        "V10__outside_scope.sql")) {
            var changed = new ArrayList<>(input);
            var old = changed.get(5);
            changed.set(5, new Source(wrong, old.bytes(), old.sha256(), old.statements()));
            assertThrows(AssertionError.class, () -> resolvedInventory(changed), wrong);
        }
        Path staged = fixtures.resolve("staged");
        Files.createDirectory(staged);
        for (var source : input.subList(4, 9))
            Files.write(staged.resolve(source.name()), source.bytes());
        assertEquals(9, stagedInventory(staged, input).size());
        Path extra = staged.resolve("R__extra.sql");
        Files.writeString(extra, "SELECT 1;");
        assertThrows(AssertionError.class, () -> stagedInventory(staged, input));
    }

    @Test
    void
            historicalProjectionDoesNotImportCurrentRuntimeVersionsAndStillRejectsDuplicateOrMissingCore()
                    throws Exception {
        assertEquals(Set.of(BASE), historicalCoreInventory(getClass().getClassLoader()).keySet());
        assertEquals(9, resolvedInventory(sources()).size());
        Path directory = fixtures.resolve("historical");
        writeDirectory(directory, List.of(BASE));
        Path jar = fixtures.resolve("historical-duplicate.jar");
        writeJar(jar, List.of(BASE[0]));
        try (var loader = loader(directory, jar)) {
            assertThrows(AssertionError.class, () -> historicalCoreInventory(loader));
        }
        Files.delete(directory.resolve("db/migration/" + BASE[3]));
        try (var loader = loader(directory)) {
            assertThrows(AssertionError.class, () -> historicalCoreInventory(loader));
        }

        writeDirectory(directory, List.of(BASE));
        Files.writeString(
                directory.resolve("db/migration/V6__tournament_management.sql"), "SELECT 1;");
        try (var loader = loader(directory)) {
            assertThrows(AssertionError.class, () -> runtimeInventory(loader));
        }
    }

    @Test
    void cleanupAlwaysStopsAndPreservesOriginalOrCleanupFailures() {
        var primary = new IllegalStateException("acceptance failure");
        var closing = new IllegalStateException("PU close failure");
        var stopping = new IllegalStateException("container stop failure");
        var stopped = new AtomicBoolean();
        assertSame(
                primary,
                cleanup(
                        primary,
                        () -> {
                            throw closing;
                        },
                        () -> {
                            stopped.set(true);
                            throw stopping;
                        }));
        assertTrue(stopped.get());
        assertArrayEquals(new Throwable[] {closing, stopping}, primary.getSuppressed());
        var stopAfterClose = new AtomicBoolean();
        assertSame(
                closing,
                cleanup(
                        null,
                        () -> {
                            throw closing;
                        },
                        () -> stopAfterClose.set(true)));
        assertTrue(stopAfterClose.get());

        var beforeAll = new IllegalStateException("partial BeforeAll");
        var stoppedWithoutUnit = new AtomicBoolean();
        assertSame(beforeAll, cleanup(beforeAll, null, () -> stoppedWithoutUnit.set(true)));
        assertTrue(stoppedWithoutUnit.get());
        assertNull(cleanup(null, null, () -> {}));
    }

    @Test
    void flywayRejectsMissingConsentIndependentlyOfFactory() throws Exception {
        try (var offline = new OfflineContainer()) {
            DataSource bound = offline.datasource();
            System.clearProperty(PROPERTY);
            assertThrows(IllegalStateException.class, () -> flyway(bound, "4", null));
        }
    }

    @Test
    void flywayRejectsEveryIncorrectOrWhitespaceModifiedConsent() throws Exception {
        try (var offline = new OfflineContainer()) {
            DataSource bound = offline.datasource();
            for (String consent :
                    List.of(
                            "",
                            "true",
                            "APPLY",
                            CONSENT.toLowerCase(),
                            " " + CONSENT,
                            CONSENT + " ",
                            CONSENT + "\n")) {
                System.setProperty(PROPERTY, consent);
                assertThrows(IllegalStateException.class, () -> flyway(bound, "4", null));
            }
        }
    }

    @Test
    void flywayRejectsUnprovenDatasourcesEvenWhenTheirUrlMatches() throws Exception {
        try (var offline = new OfflineContainer()) {
            offline.datasource();
            var plain = new DriverManagerDataSource(offline.url);
            assertThrows(IllegalStateException.class, () -> flyway(plain, "4", null));
            var arbitrary = mock(DataSource.class);
            assertThrows(IllegalStateException.class, () -> flyway(arbitrary, "4", null));
            verifyNoInteractions(arbitrary);
        }
    }

    @Test
    void flywayRejectsDatasourceWhoseExactBoundContainerStopped() throws Exception {
        try (var offline = new OfflineContainer()) {
            DataSource bound = offline.datasource();
            when(offline.container.isRunning()).thenReturn(false);

            try (var other = new OfflineContainer()) {
                other.datasource();
                assertThrows(IllegalStateException.class, () -> flyway(bound, "4", null));
            }
        }
    }

    @Test
    void flywayRejectsDatasourceWhoseContainerImageChanged() throws Exception {
        try (var offline = new OfflineContainer()) {
            DataSource bound = offline.datasource();
            when(offline.container.getDockerImageName()).thenReturn("mysql:8.0.47");
            assertThrows(IllegalStateException.class, () -> flyway(bound, "4", null));
        }
    }

    @Test
    void flywayRejectsDatasourceWhoseContainerJdbcUrlChanged() throws Exception {
        try (var offline = new OfflineContainer()) {
            DataSource bound = offline.datasource();
            when(offline.container.getJdbcUrl()).thenReturn(offline.url + "-changed");
            var failure = assertThrows(IllegalStateException.class, () -> flyway(bound, "4", null));
            assertFalse(failure.getMessage().contains(offline.url));
        }
    }

    @Test
    void flywayAcceptsValidFactoryBindingWithoutJdbcAndPreservesSafetySettings() throws Exception {
        try (var offline = new OfflineContainer()) {
            DataSource bound = offline.datasource();
            assertFalse(bound instanceof DriverManagerDataSource, "No mutable delegate exposure");
            for (Path drafts : new Path[] {null, fixtures.resolve("drafts")}) {
                configureWithoutJdbc(bound, drafts == null ? "4" : "9", drafts);
            }
        }
    }

    @Test
    void factoryAndFlywayBothRejectLocalServicePort() throws Exception {
        try (var offline = new OfflineContainer()) {
            DataSource bound = offline.datasource();
            when(offline.container.getMappedPort(3306)).thenReturn(3306);
            assertThrows(IllegalStateException.class, () -> flyway(bound, "4", null));
            assertThrows(IllegalStateException.class, offline::datasource);
        }
    }

    @Test
    void boundDatasourceRechecksConsentAndProvenanceBeforeAnyLaterConnection() throws Exception {
        try (var offline = new OfflineContainer()) {
            DataSource bound = offline.datasource();
            configureWithoutJdbc(bound, "4", null);
            System.clearProperty(PROPERTY);
            assertThrows(IllegalStateException.class, bound::getConnection);
            System.setProperty(PROPERTY, CONSENT);
            when(offline.container.getJdbcUrl()).thenReturn(offline.url + "-changed");
            assertThrows(IllegalStateException.class, bound::getConnection);
        }
    }

    @ParameterizedTest(name = "{0}: every UTC DATETIME(6) consumer")
    @ValueSource(strings = {"UTC", "Asia/Bangkok", "America/Los_Angeles"})
    void utcDatetimeBindingsAndReadbackAcrossJvmZones(String zone) throws Exception {
        var forbidden = mock(ConnectionProvider.class);
        when(forbidden.getConnection())
                .thenThrow(new AssertionError("Offline metadata must not connect"));
        var registry =
                new StandardServiceRegistryBuilder()
                        .applySetting("hibernate.dialect", "org.hibernate.dialect.MySQLDialect")
                        .applySetting("hibernate.temp.use_jdbc_metadata_defaults", false)
                        .applySetting("hibernate.hbm2ddl.auto", "none")
                        .addService(ConnectionProvider.class, forbidden)
                        .build();
        TimeZone previous = TimeZone.getDefault();
        var report =
                new StringBuilder(
                        "Offline codecs only; no MySQL schema validation or JPA DB round-trip.\n"
                                + "Hibernate=6.4.4.Final ConnectorJ=8.3.0 jdbcTimeZone=UTC connectionTimeZone=UTC\n");
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            var metadata =
                    new MetadataSources(registry)
                            .addAnnotatedClass(UserSeasonEnrollmentEntity.class)
                            .addAnnotatedClass(RankSeasonEntity.class)
                            .addAnnotatedClass(UtcInstantConverter.class)
                            .buildMetadata();
            PersistentClass mapping =
                    metadata.getEntityBinding(UserSeasonEnrollmentEntity.class.getName());
            var time = Instant.parse("2026-11-24T08:30:00.123456Z");
            var baseline =
                    new Enrollment(
                            1,
                            1,
                            1,
                            1,
                            2,
                            -17,
                            "IRON",
                            3,
                            3,
                            0,
                            0,
                            EnrollmentSource.LEGACY_CARRY_FORWARD,
                            time,
                            time);
            var entity = UserSeasonEnrollmentEntity.from(baseline);
            assertEquals(baseline, entity.snapshot());
            var options = mock(WrapperOptions.class);
            when(options.getJdbcTimeZone()).thenReturn(TimeZone.getTimeZone("UTC"));
            var scalarStatement = mock(PreparedStatement.class);
            bindEntityAttribute(
                    mapping,
                    "enrollmentSource",
                    entity.getEnrollmentSource(),
                    scalarStatement,
                    1,
                    options);
            bindEntityAttribute(
                    mapping,
                    "activationVersion",
                    entity.getActivationVersion(),
                    scalarStatement,
                    2,
                    options);
            verify(scalarStatement).setString(1, "LEGACY_CARRY_FORWARD");
            verify(scalarStatement).setInt(2, 2);

            Timestamp old =
                    LocalDateTimeJavaType.INSTANCE.unwrap(
                            LocalDateTime.ofInstant(time, ZoneOffset.UTC),
                            Timestamp.class,
                            options);
            String before =
                    mysqlTemporalLiteral(old, Calendar.getInstance(TimeZone.getTimeZone("UTC")));
            String expectedBefore =
                    switch (zone) {
                        case "Asia/Bangkok" -> "'2026-11-24 01:30:00.123456'";
                        case "America/Los_Angeles" -> "'2026-11-24 16:30:00.123456'";
                        default -> "'2026-11-24 08:30:00.123456'";
                    };
            assertEquals(expectedBefore, before);
            report.append("JVM=")
                    .append(zone)
                    .append(" legacy binding=")
                    .append(before)
                    .append('\n');
            var consumers =
                    Map.of(
                            UserSeasonEnrollmentEntity.class,
                            List.of("enrolledAt", "createdAt"),
                            RankSeasonEntity.class,
                            List.of(
                                    "startAt",
                                    "endAt",
                                    "enrollmentActivatedAt",
                                    "closedAt",
                                    "voidedAt",
                                    "createdAt",
                                    "updatedAt"));
            int fields = 0, nullable = 0;
            for (var consumer : consumers.entrySet()) {
                var annotated =
                        Arrays.stream(consumer.getKey().getDeclaredFields())
                                .filter(
                                        f ->
                                                f.isAnnotationPresent(Convert.class)
                                                        && f.getAnnotation(Convert.class)
                                                                        .converter()
                                                                == UtcInstantConverter.class)
                                .map(f -> f.getName())
                                .collect(java.util.stream.Collectors.toSet());
                assertEquals(
                        Set.copyOf(consumer.getValue()),
                        annotated,
                        "Cover every converter consumer");
                var entityMapping = metadata.getEntityBinding(consumer.getKey().getName());
                for (String field : consumer.getValue()) {
                    var column =
                            consumer.getKey().getDeclaredField(field).getAnnotation(Column.class);
                    assertEquals("datetime(6)", column.columnDefinition());
                    Instant value =
                            field.equals("startAt")
                                    ? Instant.parse("2026-11-24T08:00:00Z")
                                    : field.equals("endAt")
                                            ? Instant.parse("2026-11-24T09:00:00Z")
                                            : time;
                    String bound =
                            assertTemporalBindingAndReadback(entityMapping, field, value, options);
                    report.append(consumer.getKey().getSimpleName())
                            .append('.')
                            .append(field)
                            .append(" binding=")
                            .append(bound)
                            .append(" Instant round-trip=PASS\n");
                    fields++;
                    if (column.nullable()) {
                        assertTemporalBindingAndReadback(entityMapping, field, null, options);
                        report.append("nullable ").append(field).append(" write/read=PASS\n");
                        nullable++;
                    }
                }
            }
            assertEquals(9, fields);
            assertEquals(4, nullable);
        } finally {
            TimeZone.setDefault(previous);
            StandardServiceRegistryBuilder.destroy(registry);
        }
        verify(forbidden, never()).getConnection();
        Path evidence =
                Path.of(
                                System.getProperty("basedir", "."),
                                "../.audit-local",
                                "utc-datetime-binding-" + UUID.randomUUID())
                        .toAbsolutePath()
                        .normalize();
        Files.createDirectories(evidence);
        Files.writeString(evidence.resolve("binding.txt"), report);
        System.out.println("Offline UTC DATETIME binding evidence (" + zone + "): " + evidence);
    }

    @Test
    void converterPreservesNullsAndMicrosecondPrecision() {
        var converter = new UtcInstantConverter();
        var time = Instant.parse("2026-11-24T08:30:00.123456Z");
        assertNull(converter.convertToDatabaseColumn(null));
        assertNull(converter.convertToEntityAttribute(null));
        assertEquals(
                time, converter.convertToEntityAttribute(converter.convertToDatabaseColumn(time)));
        assertEquals(123456000, converter.convertToDatabaseColumn(time).getNanos());
        assertEquals(
                time.plusNanos(1000),
                converter.convertToEntityAttribute(
                        converter.convertToDatabaseColumn(time.plusNanos(1000))));
        assertThrows(
                IllegalArgumentException.class,
                () -> converter.convertToDatabaseColumn(time.plusNanos(1)));
        assertThrows(
                IllegalArgumentException.class,
                () -> converter.convertToDatabaseColumn(time.plusNanos(999)));
    }

    @ParameterizedTest(name = "{0}: Match DATETIME literal read/write")
    @ValueSource(strings = {"UTC", "Asia/Bangkok", "America/Los_Angeles"})
    void matchDatetimeLiteralMappingAvoidsJvmAndJdbcTimezoneShifts(String zone) throws Exception {
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            var jdbc = new com.sporthubrank.persistence.LiteralDateTimeJdbcType();
            var literal = LocalDateTime.parse("2026-11-27T08:10:00.123456");
            var options = mock(WrapperOptions.class);
            when(options.getJdbcTimeZone()).thenReturn(TimeZone.getTimeZone("UTC"));
            var statement = mock(PreparedStatement.class);
            jdbc.getBinder(LocalDateTimeJavaType.INSTANCE).bind(statement, literal, 1, options);
            verify(statement).setObject(1, literal);
            verify(statement, never()).setTimestamp(anyInt(), any(), any());
            assertEquals(
                    "'2026-11-27 08:10:00.123456'",
                    mysqlTemporalLiteral(
                            literal, Calendar.getInstance(TimeZone.getTimeZone("UTC"))));
            var rows = mock(ResultSet.class);
            when(rows.getObject(1, LocalDateTime.class)).thenReturn(literal);
            assertEquals(
                    literal,
                    jdbc.getExtractor(LocalDateTimeJavaType.INSTANCE).extract(rows, 1, options));
            jdbc.getBinder(LocalDateTimeJavaType.INSTANCE).bind(statement, null, 2, options);
            verify(statement).setNull(2, java.sql.Types.TIMESTAMP);
            when(rows.getObject(1, LocalDateTime.class)).thenReturn(null);
            when(rows.wasNull()).thenReturn(true);
            assertNull(jdbc.getExtractor(LocalDateTimeJavaType.INSTANCE).extract(rows, 1, options));
            for (String name :
                    List.of("actualStartAt", "actualEndAt", "resultEnteredAt", "ratingProcessedAt"))
                assertEquals(
                        com.sporthubrank.persistence.LiteralDateTimeJdbcType.class,
                        com.sporthub.entity.Match.class
                                .getDeclaredField(name)
                                .getAnnotation(org.hibernate.annotations.JdbcType.class)
                                .value());
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @SuppressWarnings("unchecked")
    private static String assertTemporalBindingAndReadback(
            PersistentClass mapping, String field, Instant value, WrapperOptions options)
            throws Exception {
        var type = (BasicType<Object>) mapping.getProperty(field).getType();
        assertEquals(java.sql.Types.TIMESTAMP, type.getJdbcType().getJdbcTypeCode());
        var statement = mock(PreparedStatement.class);
        bindEntityAttribute(mapping, field, value, statement, 1, options);
        String encoded = "NULL";
        if (value == null) verify(statement).setNull(1, java.sql.Types.TIMESTAMP);
        else {
            var timestamp = ArgumentCaptor.forClass(Timestamp.class);
            var calendar = ArgumentCaptor.forClass(Calendar.class);
            verify(statement).setTimestamp(eq(1), timestamp.capture(), calendar.capture());
            assertEquals(value, timestamp.getValue().toInstant());
            assertEquals("UTC", calendar.getValue().getTimeZone().getID());
            encoded = mysqlTemporalLiteral(timestamp.getValue(), calendar.getValue());
            assertEquals(
                    LocalDateTime.ofInstant(value, ZoneOffset.UTC), parseDatetimeLiteral(encoded));
        }
        String literal = encoded;
        var rows = mock(ResultSet.class);
        when(rows.getTimestamp(eq(1), any(Calendar.class)))
                .thenAnswer(
                        call -> {
                            Calendar calendar = call.getArgument(1);
                            assertEquals("UTC", calendar.getTimeZone().getID());
                            if (value == null) return null;
                            var properties = new DefaultPropertySet();
                            var settings = new Properties();
                            settings.setProperty("connectionTimeZone", "UTC");
                            settings.setProperty("forceConnectionTimeZoneToSession", "true");
                            properties.initializeProperties(settings);
                            var factory =
                                    new SqlTimestampValueFactory(
                                            properties,
                                            calendar,
                                            TimeZone.getTimeZone("UTC"),
                                            TimeZone.getTimeZone("UTC"));
                            return factory.createFromDatetime(
                                    InternalTimestamp.from(parseDatetimeLiteral(literal)));
                        });
        when(rows.wasNull()).thenReturn(value == null);
        Object relational = type.getJdbcValueExtractor().extract(rows, 1, options);
        var converter = (BasicValueConverter<Object, Object>) type.getValueConverter();
        assertNotNull(converter);
        assertEquals(value, converter.toDomainValue(relational));
        verify(rows).getTimestamp(eq(1), any(Calendar.class));
        return encoded;
    }

    private static LocalDateTime parseDatetimeLiteral(String literal) {
        return LocalDateTime.parse(literal.substring(1, literal.length() - 1).replace(' ', 'T'));
    }

    @SuppressWarnings("unchecked")
    private static void bindEntityAttribute(
            PersistentClass mapping,
            String field,
            Object value,
            PreparedStatement statement,
            int index,
            WrapperOptions options)
            throws Exception {
        var type = (BasicType<Object>) mapping.getProperty(field).getType();
        var converter = type.getValueConverter();
        Object relational = converter == null ? value : converter.toRelationalValue(value);
        type.getJdbcValueBinder().bind(statement, relational, index, options);
    }

    private static String mysqlTemporalLiteral(Object value, Calendar calendar) {
        var properties = new DefaultPropertySet();
        var settings = new Properties();
        settings.setProperty("connectionTimeZone", "UTC");
        settings.setProperty("forceConnectionTimeZoneToSession", "true");
        properties.initializeProperties(settings);
        var server = mock(ServerSession.class);
        var capabilities = mock(ServerCapabilities.class);
        when(server.getCapabilities()).thenReturn(capabilities);
        when(capabilities.serverSupportsFracSecs()).thenReturn(true);
        when(server.getDefaultTimeZone()).thenReturn(TimeZone.getTimeZone("UTC"));
        when(server.getSessionTimeZone()).thenReturn(TimeZone.getTimeZone("UTC"));
        var binding = mock(BindValue.class);
        when(binding.getValue()).thenReturn(value);
        when(binding.getCalendar()).thenReturn(calendar);
        when(binding.getMysqlType())
                .thenReturn(value instanceof Timestamp ? MysqlType.TIMESTAMP : MysqlType.DATETIME);
        AbstractValueEncoder encoder =
                value instanceof Timestamp
                        ? new SqlTimestampValueEncoder()
                        : new LocalDateTimeValueEncoder();
        encoder.init(properties, server, null);
        return encoder.getString(binding);
    }

    private static void configureWithoutJdbc(DataSource bound, String target, Path drafts) {
        var config = mock(FluentConfiguration.class, RETURNS_SELF);
        var result = mock(Flyway.class);
        when(config.load()).thenReturn(result);
        try (var api = mockStatic(Flyway.class)) {
            api.when(Flyway::configure).thenReturn(config);
            assertSame(result, flyway(bound, target, drafts));
            verify(config).dataSource(bound);
            verify(config).cleanDisabled(true);
            verify(config).createSchemas(false);
            verify(config).baselineOnMigrate(false);
            verify(config).validateOnMigrate(true);
            verify(config).outOfOrder(false);
            verify(config).placeholderReplacement(false);
            verify(config).skipDefaultCallbacks(true);
            verify(config).target(target);
            if (drafts == null) verify(config).locations("classpath:db/migration");
            else
                verify(config)
                        .locations(
                                "classpath:db/migration",
                                "filesystem:" + drafts.toString().replace('\\', '/'));
            verify(config).load();
            verifyNoMoreInteractions(config);
            verifyNoInteractions(result);
        }
    }

    private static final class OfflineContainer implements AutoCloseable {
        final MySQLContainer<?> container = mock(MySQLContainer.class);
        final String url = "jdbc:rank-harness-offline:" + UUID.randomUUID();
        private final String previousConsent = System.getProperty(PROPERTY);
        private final AtomicInteger connectionAttempts = new AtomicInteger();
        private final Driver sentinel = mock(Driver.class);

        OfflineContainer() throws Exception {
            when(container.isRunning()).thenReturn(true);
            when(container.getDockerImageName()).thenReturn(IMAGE);
            when(container.getMappedPort(3306)).thenReturn(43306);
            when(container.getJdbcUrl()).thenReturn(url);
            when(sentinel.connect(anyString(), any(Properties.class)))
                    .thenAnswer(
                            call -> {
                                if (call.<String>getArgument(0)
                                        .startsWith("jdbc:rank-harness-offline:")) {
                                    connectionAttempts.incrementAndGet();
                                    throw new AssertionError("Offline guard check attempted JDBC");
                                }
                                return null;
                            });
            DriverManager.registerDriver(sentinel);
            System.setProperty(PROPERTY, CONSENT);
        }

        DataSource datasource() {
            return RankMysqlAcceptanceSupport.datasource(container, "offline-test", "");
        }

        @Override
        public void close() throws Exception {
            try {
                DriverManager.deregisterDriver(sentinel);
            } finally {
                if (previousConsent == null) System.clearProperty(PROPERTY);
                else System.setProperty(PROPERTY, previousConsent);
            }
            assertEquals(0, connectionAttempts.get(), "No JDBC connection may be attempted");
            verify(container, never()).start();
            verify(container, never()).stop();
        }
    }

    private URLClassLoader loader(Path... roots) throws Exception {
        var urls = new java.net.URL[roots.length];
        for (int i = 0; i < roots.length; i++) urls[i] = roots[i].toUri().toURL();
        return new URLClassLoader(urls, null);
    }

    private byte[] fixtureBytes(String name) throws Exception {
        if (!Arrays.asList(BASE).contains(name))
            return "SELECT 1;".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try (var in = getClass().getResourceAsStream("/db/migration/" + name)) {
            assertNotNull(in);
            return in.readAllBytes();
        }
    }

    private void writeDirectory(Path root, List<String> names) throws Exception {
        Path directory = root.resolve("db/migration");
        Files.createDirectories(directory);
        for (String name : names) Files.write(directory.resolve(name), fixtureBytes(name));
    }

    private void writeJar(Path jar, List<String> names) throws Exception {
        try (var out = new JarOutputStream(Files.newOutputStream(jar))) {

            for (String directory : List.of("db/", "db/migration/")) {
                out.putNextEntry(new JarEntry(directory));
                out.closeEntry();
            }
            for (String name : names) {
                out.putNextEntry(new JarEntry("db/migration/" + name));
                out.write(fixtureBytes(name));
                out.closeEntry();
            }
        }
    }
}
