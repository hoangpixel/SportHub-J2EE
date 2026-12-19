package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import jakarta.persistence.*;
import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.core.internal.resource.StringResource;
import org.flywaydb.database.mysql.MySQLParser;
import org.hibernate.annotations.Immutable;
import org.junit.jupiter.api.Test;

class SeasonAuditDraftMappingTest {
    private static final Path DRAFTS =
            Path.of(
                    System.getProperty("basedir", "."),
                    "../docs/database/drafts/rank-create-season");

    @Test
    void completeV7V8FilesParseWithActualFlywayMysql9223() throws Exception {
        for (var entry :
                Map.of(
                                "V7__season_lifecycle_audits.READY-FOR-REVIEW.sql",
                                2,
                                "V8__season_results_and_terminal_audits.READY-FOR-REVIEW.sql",
                                6)
                        .entrySet()) {
            String sql = Files.readString(DRAFTS.resolve(entry.getKey()));
            var input = new CountedResource(sql);
            var config = new ClassicConfiguration();
            config.setPlaceholderReplacement(false);
            int statements = 0, triggers = 0;
            try (var iterator = new MySQLParser(config, new ParsingContext()).parse(input)) {
                while (iterator.hasNext()) {
                    var statement = iterator.next();
                    String body = statement.getSql();
                    statements++;
                    assertFalse(
                            body.lines().anyMatch(l -> l.stripLeading().startsWith("DELIMITER ")));
                    if (body.contains("CREATE TRIGGER")) {
                        triggers++;
                        assertEquals("$$", statement.getDelimiter());
                        assertTrue(body.stripTrailing().endsWith("END"));
                        assertTrue(body.contains("SIGNAL SQLSTATE '45000'"));
                    } else assertTrue(body.contains("CREATE TABLE"));
                }
            }
            assertTrue(input.eof);
            assertEquals(sql.length(), input.count);
            assertEquals(entry.getValue().intValue(), statements);
            assertEquals(entry.getValue() == 2 ? 1 : 3, triggers);
            assertNull(getClass().getResource("/db/migration/" + entry.getKey()));
            System.out.println(
                    entry.getKey()
                            + " parsedToEOF=true statements="
                            + statements
                            + " triggers="
                            + triggers);
        }
    }

    @Test
    void allFourMappingsAreInsertOnlyUtcAndMatchDraftColumns() throws Exception {
        String sql =
                Files.readString(DRAFTS.resolve("V7__season_lifecycle_audits.READY-FOR-REVIEW.sql"))
                        + Files.readString(
                                DRAFTS.resolve(
                                        "V8__season_results_and_terminal_audits.READY-FOR-REVIEW.sql"));
        for (Class<?> type :
                List.of(
                        RankSeasonLifecycleAuditEntity.class,
                        UserSeasonRankResultEntity.class,
                        RankSeasonFinalizationAuditEntity.class,
                        RankSeasonVoidAuditEntity.class)) {
            assertTrue(type.isAnnotationPresent(Immutable.class));
            assertFalse(type.getPackageName().startsWith("com.sporthub."));
            assertTrue(
                    sql.contains("CREATE TABLE " + type.getAnnotation(Table.class).name() + " ("));
            assertEquals(Long.class, type.getDeclaredField("id").getType());
            assertTrue(type.getDeclaredField("id").isAnnotationPresent(GeneratedValue.class));
            for (var field : type.getDeclaredFields()) {
                Column column = field.getAnnotation(Column.class);
                if (column == null) continue;
                assertFalse(column.updatable());
                String ddlType =
                        field.getType() == long.class || field.getType() == Long.class
                                ? "BIGINT"
                                : field.getType() == int.class
                                        ? "INT"
                                        : field.getType() == Instant.class
                                                ? "DATETIME(6)"
                                                : "VARCHAR(" + column.length() + ")";
                assertTrue(
                        sql.contains(column.name() + " " + ddlType),
                        type.getSimpleName() + "." + field.getName());
                if (field.getType() == Instant.class) {
                    assertEquals("datetime(6)", column.columnDefinition());
                    assertEquals(
                            UtcInstantConverter.class,
                            field.getAnnotation(Convert.class).converter());
                }
            }
        }
        var now = Instant.parse("2026-11-27T08:30:00.123456Z");
        var data = new UserSeasonRankResultEntity.Data(5, 7, -101, "IRON", 1, 3, 1, 1, 1, -51, now);
        var result = UserSeasonRankResultEntity.from(data);
        assertNull(result.getId());
        assertEquals(-101, result.getFinalRating());
        assertEquals(-51, result.getNextSeasonInitialRating());
        assertEquals(now, result.getArchivedAt());
        assertTrue(sql.contains("FLOOR(final_rating * 0.50)"));
    }

    private static final class CountedResource extends StringResource {
        long count;
        boolean eof;

        CountedResource(String sql) {
            super(sql);
        }

        @Override
        public Reader read() {
            return new FilterReader(super.read()) {
                @Override
                public int read() throws IOException {
                    int c = super.read();
                    if (c < 0) eof = true;
                    else count++;
                    return c;
                }

                @Override
                public int read(char[] b, int offset, int length) throws IOException {
                    int c = super.read(b, offset, length);
                    if (c < 0) eof = true;
                    else count += c;
                    return c;
                }
            };
        }
    }
}
