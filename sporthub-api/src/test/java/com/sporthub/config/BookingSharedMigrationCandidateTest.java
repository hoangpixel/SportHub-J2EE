package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.database.mysql.MySQLParser;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class BookingSharedMigrationCandidateTest {
    static final String SCRIPT = "V24__booking_payment_voucher_review_payos.sql";

    static String source() throws Exception {
        try (var in = new ClassPathResource("db/booking/" + SCRIPT).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static List<String> statements() throws Exception {
        var config = new ClassicConfiguration();
        config.setPlaceholderReplacement(false);
        var result = new ArrayList<String>();
        try (var parsed =
                new MySQLParser(config, new ParsingContext())
                        .parse(MembershipMigrationManifest.resource(SCRIPT, source()))) {
            while (parsed.hasNext()) result.add(parsed.next().getSql());
        }
        return result;
    }

    @Test
    void completeMysqlScriptParsesAndPreflightsBeforeBusinessDdl() throws Exception {
        var sql = statements();
        assertEquals(12, sql.size());
        assertTrue(sql.get(0).contains("CREATE PROCEDURE sporthub_booking_v24_preflight"));
        assertTrue(sql.get(1).startsWith("CALL sporthub_booking_v24_preflight"));
        assertTrue(sql.get(2).startsWith("DROP PROCEDURE sporthub_booking_v24_preflight"));
        assertTrue(sql.get(0).contains("creation time requires explicit reconciliation"));
        assertFalse(source().contains("IF NOT EXISTS"), "Do not silently accept an unknown schema");
        for (String statement : sql) {
            assertFalse(statement.contains("DELIMITER"));
            assertFalse(
                    statement.matches(
                            "(?is).*\\b(DROP TABLE|TRUNCATE|DELETE FROM|REPLACE INTO)\\b.*"));
        }
    }

    @Test
    void onlyMissingDomainTablesAreCreatedAndExistingReservationsAreExtended() throws Exception {
        var created = new LinkedHashSet<String>();
        for (String statement : statements()) {
            var match =
                    java.util.regex.Pattern.compile("(?im)^CREATE TABLE (\\w+)").matcher(statement);
            if (match.find()) created.add(match.group(1));
        }
        assertEquals(
                Set.of("vouchers", "payments", "reviews", "voucher_usages", "payos_webhook_events"),
                created);
        assertTrue(source().contains("UNIQUE (booking_id)"));
        assertTrue(source().contains("UNIQUE (order_code)"));
        assertTrue(source().contains("UNIQUE (voucher_id,user_id,booking_id)"));
        assertTrue(source().contains("ON booking_details(court_id,booking_date,time_slot_id)"));
        assertTrue(source().contains("WHERE b.created_at IS NULL"));
        assertFalse(source().contains("NOW()"), "Do not fabricate historical timestamps");
    }

    @Test
    void officialProviderStillSelectsExactlyTeamV1ToV15AndRejectsUnapprovedSuffix()
            throws Exception {
        var sources =
                DevelopmentV13Bootstrap.sources(
                        new MockEnvironment().withProperty("sporthub.batch.enabled", "true"));
        assertEquals(15, sources.size());
        assertTrue(sources.containsKey(SeasonTimeSchemaVerifier.SCRIPT));
        assertTrue(sources.containsKey(BatchSchemaVerifier.SCRIPT));
        assertFalse(sources.containsKey(SCRIPT));
        assertFalse(sources.containsKey(BookingParityMigration.SCRIPT));
        assertFalse(sources.containsKey(BookingParityMigration.PAYOS_SCRIPT));
        var facts = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int rank = 0;
        for (var entry : sources.entrySet())
            facts.add(
                    new SeasonRegistrationCandidate.Applied(
                            ++rank,
                            Integer.toString(rank),
                            entry.getKey(),
                            MembershipMigrationManifest.checksum(
                                    entry.getKey(),
                                    new String(entry.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(sources, facts));
        facts.add(
                new SeasonRegistrationCandidate.Applied(
                        16,
                        "22",
                        SCRIPT,
                        MembershipMigrationManifest.checksum(SCRIPT, source()),
                        true,
                        "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(sources, facts));
    }
}
