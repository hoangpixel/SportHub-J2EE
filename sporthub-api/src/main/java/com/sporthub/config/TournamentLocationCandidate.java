package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;
import org.springframework.core.io.ClassPathResource;

public final class TournamentLocationCandidate {
    public static final String SCRIPT = "V7__tournament_default_courts.sql";
    public static final String SHA256 =
            "d85cb6231409a4f006202d34aa7410c145e7c6c3c4c3ddb9b59206ca503f7fe6";

    private TournamentLocationCandidate() {}

    public static String source() {
        try (var in = new ClassPathResource("db/migration/" + SCRIPT).getInputStream()) {
            String sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            require(
                    SHA256.equals(
                            MembershipMigrationManifest.sha(
                                    sql.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8))));
            return sql;
        } catch (Exception failure) {
            throw new IllegalStateException("V7 source rejected");
        }
    }

    static void requireNoObjects(Function<String, List<Map<String, Object>>> query) {
        require(
                query.apply(
                                "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='tournament_default_courts'")
                        .isEmpty());
        require(
                query.apply(
                                "SELECT INDEX_NAME FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND INDEX_NAME IN ('uk_tournament_location_identity','uk_court_location_identity')")
                        .isEmpty());
    }

    static void verifyMetadata(Function<String, List<Map<String, Object>>> query) {
        String sql = source();
        var history =
                query.apply(
                        "SELECT script,checksum,success FROM flyway_schema_history WHERE version='7'");
        require(
                history.size() == 1
                        && SCRIPT.equals(text(history.getFirst(), "script"))
                        && number(history.getFirst(), "checksum")
                                == MembershipMigrationManifest.checksum(SCRIPT, sql)
                        && number(history.getFirst(), "success") == 1);
        var tables =
                query.apply(
                        "SELECT TABLE_TYPE,ENGINE,TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='tournament_default_courts'");
        require(
                tables.size() == 1
                        && "BASE TABLE".equals(text(tables.getFirst(), "TABLE_TYPE"))
                        && "InnoDB".equals(text(tables.getFirst(), "ENGINE"))
                        && "utf8mb4_0900_ai_ci".equals(text(tables.getFirst(), "TABLE_COLLATION")));
        var columns =
                query.apply(
                        "SELECT COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE,EXTRA,COLUMN_DEFAULT FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='tournament_default_courts'");
        require(
                columns.size() == 4
                        && columns.stream()
                                .map(r -> text(r, "COLUMN_NAME"))
                                .collect(java.util.stream.Collectors.toSet())
                                .equals(Set.of("tournament_id", "venue_id", "sport_id", "court_id"))
                        && columns.stream()
                                .allMatch(
                                        r ->
                                                "bigint".equalsIgnoreCase(text(r, "COLUMN_TYPE"))
                                                        && "NO".equals(text(r, "IS_NULLABLE"))
                                                        && "".equals(text(r, "EXTRA"))
                                                        && r.get("COLUMN_DEFAULT") == null));
        var parents =
                query.apply(
                        "SELECT TABLE_NAME,COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('tournaments','courts') AND COLUMN_NAME IN ('id','venue_id','sport_id')");
        require(parents.size() == 6);
        for (String table : List.of("tournaments", "courts"))
            for (String col : List.of("id", "venue_id", "sport_id")) {
                var r = single(parents, "TABLE_NAME", table, "COLUMN_NAME", col);
                require(
                        "bigint".equalsIgnoreCase(text(r, "COLUMN_TYPE"))
                                && (table.equals("tournaments") && col.equals("venue_id")
                                                ? "YES"
                                                : "NO")
                                        .equals(text(r, "IS_NULLABLE")));
            }
        var keys =
                query.apply(
                        "SELECT TABLE_NAME,INDEX_NAME,COLUMN_NAME,SEQ_IN_INDEX,NON_UNIQUE,SUB_PART,EXPRESSION,INDEX_TYPE,IS_VISIBLE FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('tournaments','courts','tournament_default_courts') ORDER BY TABLE_NAME,INDEX_NAME,SEQ_IN_INDEX");
        key(
                keys,
                "tournaments",
                "uk_tournament_location_identity",
                List.of("id", "venue_id", "sport_id"),
                0);
        key(keys, "courts", "uk_court_location_identity", List.of("id", "venue_id", "sport_id"), 0);
        key(keys, "tournament_default_courts", "PRIMARY", List.of("tournament_id"), 0);
        key(
                keys,
                "tournament_default_courts",
                "fk_default_court_tournament",
                List.of("tournament_id", "venue_id", "sport_id"),
                1);
        key(
                keys,
                "tournament_default_courts",
                "fk_default_court_identity",
                List.of("court_id", "venue_id", "sport_id"),
                1);
        require(
                keys.stream()
                                .filter(
                                        r ->
                                                "tournament_default_courts"
                                                        .equals(text(r, "TABLE_NAME")))
                                .count()
                        == 7);
        var fks =
                query.apply(
                        "SELECT k.CONSTRAINT_NAME,k.COLUMN_NAME,k.ORDINAL_POSITION,k.REFERENCED_TABLE_SCHEMA,k.REFERENCED_TABLE_NAME,k.REFERENCED_COLUMN_NAME,r.UPDATE_RULE,r.DELETE_RULE FROM information_schema.KEY_COLUMN_USAGE k JOIN information_schema.REFERENTIAL_CONSTRAINTS r ON r.CONSTRAINT_SCHEMA=k.CONSTRAINT_SCHEMA AND r.TABLE_NAME=k.TABLE_NAME AND r.CONSTRAINT_NAME=k.CONSTRAINT_NAME WHERE k.TABLE_SCHEMA=DATABASE() AND k.TABLE_NAME='tournament_default_courts' ORDER BY k.ORDINAL_POSITION");
        require(fks.size() == 6);
        var identity = query.apply("SELECT DATABASE() AS db");
        require(identity.size() == 1);
        String schema = text(identity.getFirst(), "db");
        require(DevelopmentV13Bootstrap.validSchema(schema));
        fk(
                fks,
                "fk_default_court_tournament",
                List.of("tournament_id", "venue_id", "sport_id"),
                "tournaments",
                schema);
        fk(
                fks,
                "fk_default_court_identity",
                List.of("court_id", "venue_id", "sport_id"),
                "courts",
                schema);
        require(
                query.apply(
                                "SELECT CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS WHERE CONSTRAINT_SCHEMA=DATABASE() AND TABLE_NAME='tournament_default_courts' AND CONSTRAINT_TYPE='CHECK'")
                        .isEmpty());
        require(
                query.apply(
                                "SELECT TRIGGER_NAME FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE() AND EVENT_OBJECT_TABLE='tournament_default_courts'")
                        .isEmpty());
    }

    private static void key(
            List<Map<String, Object>> rows,
            String table,
            String name,
            List<String> columns,
            int nonUnique) {
        var filtered =
                rows.stream()
                        .filter(
                                r ->
                                        table.equals(text(r, "TABLE_NAME"))
                                                && name.equals(text(r, "INDEX_NAME")))
                        .toList();
        require(filtered.stream().map(r -> text(r, "COLUMN_NAME")).toList().equals(columns));
        for (int i = 0; i < filtered.size(); i++) {
            var r = filtered.get(i);
            require(
                    number(r, "SEQ_IN_INDEX") == i + 1
                            && number(r, "NON_UNIQUE") == nonUnique
                            && r.get("SUB_PART") == null
                            && r.get("EXPRESSION") == null
                            && "BTREE".equals(text(r, "INDEX_TYPE"))
                            && "YES".equals(text(r, "IS_VISIBLE")));
        }
    }

    private static void fk(
            List<Map<String, Object>> rows,
            String name,
            List<String> columns,
            String parent,
            String schema) {
        var filtered = rows.stream().filter(r -> name.equals(text(r, "CONSTRAINT_NAME"))).toList();
        require(
                filtered.stream().map(r -> text(r, "COLUMN_NAME")).toList().equals(columns)
                        && filtered.stream()
                                .map(r -> text(r, "REFERENCED_COLUMN_NAME"))
                                .toList()
                                .equals(List.of("id", "venue_id", "sport_id")));
        for (int i = 0; i < filtered.size(); i++) {
            var r = filtered.get(i);
            require(
                    number(r, "ORDINAL_POSITION") == i + 1
                            && schema.equals(text(r, "REFERENCED_TABLE_SCHEMA"))
                            && parent.equals(text(r, "REFERENCED_TABLE_NAME"))
                            && "RESTRICT".equals(text(r, "UPDATE_RULE"))
                            && "RESTRICT".equals(text(r, "DELETE_RULE")));
        }
    }

    private static Map<String, Object> single(List<Map<String, Object>> rows, String... pairs) {
        var found =
                rows.stream()
                        .filter(
                                r -> {
                                    for (int i = 0; i < pairs.length; i += 2)
                                        if (!pairs[i + 1].equals(text(r, pairs[i]))) return false;
                                    return true;
                                })
                        .toList();
        require(found.size() == 1);
        return found.getFirst();
    }

    private static String text(Map<String, Object> row, String key) {
        var v = row.get(key);
        return v == null ? "" : v.toString();
    }

    private static long number(Map<String, Object> row, String key) {
        var v = row.get(key);
        return Boolean.TRUE.equals(v) ? 1 : v instanceof Number n ? n.longValue() : Long.MIN_VALUE;
    }

    private static void require(boolean ok) {
        if (!ok) throw new IllegalStateException("V7 schema verification rejected");
    }
}
