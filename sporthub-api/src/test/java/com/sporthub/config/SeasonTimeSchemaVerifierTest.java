package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SeasonTimeSchemaVerifierTest {
    TournamentResultSchemaModel model() {
        var m =
                TournamentUnrankedSchemaVerifier.model(
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT));
        RankTerminalSchemaVerifier.extend(
                m, new String(RankTerminalSchemaVerifier.source(), StandardCharsets.UTF_8));
        return m;
    }

    @Test
    void exactForwardSourceParsesOnlyTwoDropsAndTwoCreates() throws Exception {
        byte[] bytes = SeasonTimeSchemaVerifier.source();
        assertEquals(SeasonTimeSchemaVerifier.SHA, MembershipMigrationManifest.sha(bytes));
        String sql = new String(bytes, StandardCharsets.UTF_8);
        assertTrue(sql.contains("PRECEDES tr_start_tournament_status"));
        var config = new org.flywaydb.core.api.configuration.ClassicConfiguration();
        config.setPlaceholderReplacement(false);
        var statements = new ArrayList<String>();
        try (var parsed =
                new org.flywaydb.database.mysql.MySQLParser(
                                config, new org.flywaydb.core.internal.parser.ParsingContext())
                        .parse(
                                MembershipMigrationManifest.resource(
                                        SeasonTimeSchemaVerifier.SCRIPT, sql))) {
            while (parsed.hasNext()) statements.add(parsed.next().getSql());
        }
        assertEquals(4, statements.size());
        assertEquals(
                2,
                statements.stream()
                        .filter(
                                s ->
                                        s.replaceAll("(?m)--[^\\r\\n]*", "")
                                                .strip()
                                                .startsWith("DROP TRIGGER"))
                        .count());
        assertFalse(sql.contains("ALTER TABLE"));
        assertFalse(sql.contains("UPDATE tournaments"));
        assertFalse(
                RuntimeMigrationSelection.repositorySources()
                        .containsKey(SeasonTimeSchemaVerifier.SCRIPT));
    }

    @Test
    void onlyTwoBodiesChangeAndActionOrdersArePreserved() {
        var m = model();
        var old = List.copyOf(m.model.triggers);
        SeasonTimeSchemaVerifier.extend(m);
        assertEquals(old.size(), m.model.triggers.size());
        int changed = 0;
        for (int i = 0; i < old.size(); i++) {
            var before = old.get(i);
            var after = m.model.triggers.get(i);
            assertEquals(before.name(), after.name());
            assertEquals(before.order(), after.order());
            assertEquals(before.table(), after.table());
            assertEquals(before.event(), after.event());
            if (!before.body().equals(after.body())) {
                changed++;
                assertTrue(
                        Set.of("tr_v2_binding_insert", "tr_v2_tournament_period")
                                .contains(after.name()));
            }
        }
        assertEquals(2, changed);
        var fixture = new TournamentResultSchemaVerifierTest.Fixture(m);
        assertDoesNotThrow(
                () ->
                        TournamentResultSchemaVerifier.verifyObjects(
                                fixture::query, m, TournamentResultSchemaVerifierTest.SCHEMA));
        var row =
                fixture.facts.get("TRIGGERS").stream()
                        .filter(r -> r.get("TRIGGER_NAME").equals("tr_v2_tournament_period"))
                        .findFirst()
                        .orElseThrow();
        Object body = row.get("ACTION_STATEMENT");
        row.put("ACTION_STATEMENT", "BEGIN SELECT 1; END");
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentResultSchemaVerifier.verifyObjects(
                                fixture::query, m, TournamentResultSchemaVerifierTest.SCHEMA));
        row.put("ACTION_STATEMENT", body);
        row.put("ACTION_ORDER", 999);
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentResultSchemaVerifier.verifyObjects(
                                fixture::query, m, TournamentResultSchemaVerifierTest.SCHEMA));
    }

    @Test
    void fourteenHistoryRejectsCorruptMissingAndFailedForwardRow() {
        var sources = DevelopmentV13Bootstrap.sources();
        var facts = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int i = 0;
        for (var e : sources.entrySet())
            facts.add(
                    new SeasonRegistrationCandidate.Applied(
                            ++i,
                            Integer.toString(i),
                            e.getKey(),
                            MembershipMigrationManifest.checksum(
                                    e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        assertDoesNotThrow(
                () ->
                        SeasonTimeSchemaVerifier.history(
                                RuntimeMigrationSelection.sources(),
                                sources.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                                facts));
        assertThrows(
                IllegalStateException.class,
                () ->
                        SeasonTimeSchemaVerifier.history(
                                RuntimeMigrationSelection.sources(),
                                sources.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                                facts.subList(0, 13)));
        var last = facts.getLast();
        facts.set(
                13,
                new SeasonRegistrationCandidate.Applied(
                        14, "14", last.script(), last.checksum() + 1, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        SeasonTimeSchemaVerifier.history(
                                RuntimeMigrationSelection.sources(),
                                sources.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                                facts));
        facts.set(
                13,
                new SeasonRegistrationCandidate.Applied(
                        14, "14", last.script(), last.checksum(), false, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        SeasonTimeSchemaVerifier.history(
                                RuntimeMigrationSelection.sources(),
                                sources.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                                facts));
    }
}
