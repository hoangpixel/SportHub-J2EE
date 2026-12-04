package com.sporthub.config;

import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class TournamentSchemaVerifier {
    private static final String TABLES =
            "('tournament_management_state','tournament_management_commands')";
    private final JdbcTemplate jdbc;
    private final Environment environment;

    public TournamentSchemaVerifier(JdbcTemplate jdbc, Environment environment) {
        this.jdbc = jdbc;
        this.environment = environment;
    }

    public void verify() {
        version();
    }

    public int version() {
        if (CloudRuntime.active(environment)) {
            CloudRuntime.verifyInstalled(environment, jdbc.getDataSource());
            return 7;
        }
        require(
                PortableDevelopmentGuard.active(environment),
                "Tournament writes require verified local dev");
        String schema = PortableDevelopmentGuard.configured(environment).schema();
        if (DevelopmentV13Bootstrap.enabled(environment)) {
            DevelopmentV13Bootstrap.verifyInstalled(environment, jdbc.getDataSource());
            return 7;
        }
        if (LocalV12Application.enabled(environment)) {
            LocalV12Application.verify(environment, jdbc.getDataSource());
            return 7;
        }
        if (DevelopmentAutoMigration.enabled(environment)) {
            DevelopmentAutoMigration.verifyInstalled(environment, jdbc.getDataSource());
            return 7;
        }
        if (LocalDevelopmentV11Upgrade.requested(environment)) {
            LocalDevelopmentV11Upgrade.verifyInstalled(environment, jdbc.getDataSource());
            return 7;
        }
        var sources = RuntimeMigrationManifest.installed(environment, jdbc.getDataSource());
        verify(jdbc::queryForList, sources, schema);
        return sources.size();
    }

    static void verify(
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> sources,
            String schema) {
        RuntimeMigrationManifest.requireSources(sources);
        require((DevelopmentV13Bootstrap.validSchema(schema)), "Tournament V6 is local-dev only");
        var identity =
                query.apply(
                        "SELECT DATABASE() AS db,@@foreign_key_checks AS fk,@@unique_checks AS uk,@@sql_mode AS mode");
        require(
                identity.size() == 1
                        && schema.equals(text(identity.getFirst(), "db"))
                        && number(identity.getFirst(), "fk") == 1
                        && number(identity.getFirst(), "uk") == 1
                        && text(identity.getFirst(), "mode").contains("NO_ENGINE_SUBSTITUTION")
                        && (text(identity.getFirst(), "mode").contains("STRICT_TRANS_TABLES")
                                || text(identity.getFirst(), "mode").contains("STRICT_ALL_TABLES")),
                "V6 database/session scope rejected");
        var history =
                query.apply(
                        "SELECT version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank");
        require(history.size() == sources.size(), "Exact approved Tournament history required");
        int version = 0;
        for (var source : sources.entrySet()) {
            var row = history.get(version++);
            require(
                    Integer.toString(version).equals(text(row, "version"))
                            && source.getKey().equals(text(row, "script"))
                            && "SQL".equals(text(row, "type"))
                            && number(row, "success") == 1
                            && number(row, "checksum")
                                    == MembershipMigrationManifest.checksum(
                                            source.getKey(), source.getValue()),
                    "V6 history checksum/status mismatch");
        }
        verifyParents(query);
        String sql = sources.get(RuntimeMigrationManifest.SCRIPT);
        var blocks = new LinkedHashMap<String, String>();
        var tables =
                Pattern.compile("(?is)CREATE TABLE (\\w+) \\((.*?)\\) ENGINE=InnoDB").matcher(sql);
        while (tables.find()) blocks.put(tables.group(1), tables.group(2));
        require(blocks.size() == 2, "V6 source tables missing");
        var actualTables =
                query.apply(
                        "SELECT TABLE_NAME,ENGINE,TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN "
                                + TABLES);
        require(actualTables.size() == 2, "V6 tables missing");
        for (var table : blocks.keySet()) {
            var row = single(actualTables, "TABLE_NAME", table);
            require(
                    "InnoDB".equals(text(row, "ENGINE"))
                            && "utf8mb4_0900_ai_ci".equals(text(row, "TABLE_COLLATION")),
                    "V6 storage mismatch");
        }
        var columns =
                query.apply(
                        "SELECT TABLE_NAME,COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE,DATETIME_PRECISION,EXTRA,COLLATION_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN "
                                + TABLES);
        var keys =
                query.apply(
                        "SELECT TABLE_NAME,INDEX_NAME,COLUMN_NAME,SEQ_IN_INDEX,SUB_PART,EXPRESSION,INDEX_TYPE,IS_VISIBLE FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN "
                                + TABLES
                                + " AND NON_UNIQUE=0 ORDER BY TABLE_NAME,INDEX_NAME,SEQ_IN_INDEX");
        var fks =
                query.apply(
                        "SELECT k.TABLE_NAME,k.CONSTRAINT_NAME,k.COLUMN_NAME,k.REFERENCED_TABLE_NAME,k.REFERENCED_COLUMN_NAME,r.UPDATE_RULE,r.DELETE_RULE FROM information_schema.KEY_COLUMN_USAGE k JOIN information_schema.REFERENTIAL_CONSTRAINTS r ON r.CONSTRAINT_SCHEMA=k.CONSTRAINT_SCHEMA AND r.TABLE_NAME=k.TABLE_NAME AND r.CONSTRAINT_NAME=k.CONSTRAINT_NAME WHERE k.TABLE_SCHEMA=DATABASE() AND k.REFERENCED_TABLE_SCHEMA=DATABASE() AND k.TABLE_NAME IN "
                                + TABLES
                                + " ORDER BY k.ORDINAL_POSITION");
        var checks =
                query.apply(
                        "SELECT t.TABLE_NAME,t.CONSTRAINT_NAME,t.ENFORCED,c.CHECK_CLAUSE FROM information_schema.TABLE_CONSTRAINTS t JOIN information_schema.CHECK_CONSTRAINTS c ON c.CONSTRAINT_SCHEMA=t.CONSTRAINT_SCHEMA AND c.CONSTRAINT_NAME=t.CONSTRAINT_NAME WHERE t.CONSTRAINT_SCHEMA=DATABASE() AND t.TABLE_NAME IN "
                                + TABLES
                                + " AND t.CONSTRAINT_TYPE='CHECK'");
        for (var block : blocks.entrySet()) {
            String table = block.getKey(), body = block.getValue();
            int columnCount = 0;
            var expectedKeys = new LinkedHashMap<String, List<String>>();
            var cols =
                    Pattern.compile(
                                    "(?im)^\\s*(\\w+) (BIGINT|VARCHAR\\(\\d+\\)|CHAR\\(\\d+\\)|BOOLEAN|DATETIME\\(6\\)|JSON) ([^\\r\\n]*)")
                            .matcher(body);
            while (cols.find()) {
                columnCount++;
                String name = cols.group(1), type = cols.group(2), definition = cols.group(3);
                var row = single(columns, "TABLE_NAME", table, "COLUMN_NAME", name);
                String actual = text(row, "COLUMN_TYPE").toLowerCase(Locale.ROOT);
                boolean correct =
                        type.equals("BOOLEAN")
                                ? Set.of("tinyint(1)", "tinyint").contains(actual)
                                : type.equalsIgnoreCase(actual);
                require(
                        correct
                                && (definition.contains("NOT NULL") ? "NO" : "YES")
                                        .equals(text(row, "IS_NULLABLE"))
                                && text(row, "EXTRA").isEmpty(),
                        "V6 column type/nullability mismatch");
                if (type.startsWith("CHAR") || type.startsWith("VARCHAR"))
                    require(
                            (definition.contains("ascii_bin") ? "ascii_bin" : "utf8mb4_0900_ai_ci")
                                    .equals(text(row, "COLLATION_NAME")),
                            "V6 column collation mismatch");
                if (type.equals("DATETIME(6)"))
                    require(
                            number(row, "DATETIME_PRECISION") == 6,
                            "V6 microsecond timestamp required");
                if (definition.contains("PRIMARY KEY")) expectedKeys.put("PRIMARY", List.of(name));
            }
            require(
                    columns.stream().filter(r -> table.equals(text(r, "TABLE_NAME"))).count()
                            == columnCount,
                    "Unexpected V6 columns");
            var unique =
                    Pattern.compile("(?is)CONSTRAINT (\\w+) UNIQUE \\(([^)]+)\\)").matcher(body);
            while (unique.find()) expectedKeys.put(unique.group(1), names(unique.group(2)));
            var tableKeys = keys.stream().filter(r -> table.equals(text(r, "TABLE_NAME"))).toList();
            require(
                    tableKeys.stream().map(r -> text(r, "INDEX_NAME")).distinct().count()
                            == expectedKeys.size(),
                    "Unexpected/missing V6 unique keys");
            for (var key : expectedKeys.entrySet()) {
                var rows =
                        tableKeys.stream()
                                .filter(r -> key.getKey().equals(text(r, "INDEX_NAME")))
                                .toList();
                require(
                        rows.stream()
                                .map(r -> text(r, "COLUMN_NAME"))
                                .toList()
                                .equals(key.getValue()),
                        "V6 unique key mismatch");
                for (int i = 0; i < rows.size(); i++) {
                    var r = rows.get(i);
                    require(
                            number(r, "SEQ_IN_INDEX") == i + 1
                                    && value(r, "SUB_PART") == null
                                    && value(r, "EXPRESSION") == null
                                    && "BTREE".equals(text(r, "INDEX_TYPE"))
                                    && "YES".equals(text(r, "IS_VISIBLE")),
                            "V6 key prefix/expression/order mismatch");
                }
            }
            var fk =
                    Pattern.compile(
                                    "(?is)CONSTRAINT (\\w+) FOREIGN KEY \\(([^)]+)\\) REFERENCES (\\w+)\\(([^)]+)\\) ON UPDATE RESTRICT ON DELETE RESTRICT")
                            .matcher(body);
            int fkColumns = 0;
            while (fk.find()) {
                var children = names(fk.group(2));
                fkColumns += children.size();
                String constraint = fk.group(1), parent = fk.group(3);
                var rows =
                        fks.stream()
                                .filter(
                                        r ->
                                                table.equals(text(r, "TABLE_NAME"))
                                                        && constraint.equals(
                                                                text(r, "CONSTRAINT_NAME")))
                                .toList();
                require(
                        rows.stream().map(r -> text(r, "COLUMN_NAME")).toList().equals(children)
                                && rows.stream()
                                        .map(r -> text(r, "REFERENCED_COLUMN_NAME"))
                                        .toList()
                                        .equals(names(fk.group(4)))
                                && rows.stream()
                                        .allMatch(
                                                r ->
                                                        parent.equals(
                                                                        text(
                                                                                r,
                                                                                "REFERENCED_TABLE_NAME"))
                                                                && "RESTRICT"
                                                                        .equals(
                                                                                text(
                                                                                        r,
                                                                                        "UPDATE_RULE"))
                                                                && "RESTRICT"
                                                                        .equals(
                                                                                text(
                                                                                        r,
                                                                                        "DELETE_RULE"))),
                        "V6 FK definition mismatch");
            }
            require(
                    fks.stream().filter(r -> table.equals(text(r, "TABLE_NAME"))).count()
                            == fkColumns,
                    "Unexpected V6 foreign keys");
            var ck = Pattern.compile("(?is)CONSTRAINT (\\w+) CHECK\\s*\\(").matcher(body);
            int checkCount = 0;
            while (ck.find()) {
                checkCount++;
                var row = single(checks, "TABLE_NAME", table, "CONSTRAINT_NAME", ck.group(1));
                require(
                        "YES".equals(text(row, "ENFORCED"))
                                && MembershipSchemaVerifier.checkExpression(
                                                expression(body, ck.end() - 1))
                                        .equals(
                                                MembershipSchemaVerifier.checkExpression(
                                                        text(row, "CHECK_CLAUSE"))),
                        "V6 CHECK definition mismatch");
            }
            require(
                    checks.stream().filter(r -> table.equals(text(r, "TABLE_NAME"))).count()
                            == checkCount,
                    "Unexpected/missing V6 CHECK constraints");
        }
        var triggers =
                query.apply(
                        "SELECT TRIGGER_NAME,EVENT_OBJECT_TABLE,ACTION_TIMING,EVENT_MANIPULATION,ACTION_STATEMENT FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE() AND EVENT_OBJECT_TABLE IN "
                                + TABLES);
        var tr =
                Pattern.compile(
                                "(?is)CREATE TRIGGER (\\w+) BEFORE (UPDATE|DELETE) ON (\\w+) FOR EACH ROW\\s*(.*?)\\$\\$")
                        .matcher(sql);
        int triggerCount = 0;
        while (tr.find()) {
            triggerCount++;
            var r = single(triggers, "TRIGGER_NAME", tr.group(1));
            require(
                    tr.group(3).equals(text(r, "EVENT_OBJECT_TABLE"))
                            && "BEFORE".equals(text(r, "ACTION_TIMING"))
                            && tr.group(2).equals(text(r, "EVENT_MANIPULATION"))
                            && MembershipSchemaVerifier.canonical(tr.group(4))
                                    .equals(
                                            MembershipSchemaVerifier.canonical(
                                                    text(r, "ACTION_STATEMENT"))),
                    "V6 immutable command trigger mismatch");
        }
        require(
                triggerCount == 2 && triggers.size() == 2,
                "Exact V6 triggers required; TRIGGER metadata visibility required");
        if (sources.size() == 7) TournamentLocationCandidate.verifyMetadata(query);
    }

    static void verifyParents(Function<String, List<Map<String, Object>>> query) {
        var rows =
                query.apply(
                        "SELECT TABLE_NAME,COLUMN_TYPE,IS_NULLABLE,COLUMN_KEY FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('users','tournaments') AND COLUMN_NAME='id'");
        require(rows.size() == 2, "V6 parent tables missing");
        for (String table : List.of("users", "tournaments")) {
            var r = single(rows, "TABLE_NAME", table);
            require(
                    "bigint".equalsIgnoreCase(text(r, "COLUMN_TYPE"))
                            && "NO".equals(text(r, "IS_NULLABLE"))
                            && "PRI".equals(text(r, "COLUMN_KEY")),
                    "V6 signed BIGINT parent identity required");
        }
    }

    static void requireNoObjects(Function<String, List<Map<String, Object>>> query) {
        var tables =
                query.apply(
                        "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN "
                                + TABLES);
        var triggers =
                query.apply(
                        "SELECT TRIGGER_NAME FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE() AND (EVENT_OBJECT_TABLE IN "
                                + TABLES
                                + " OR TRIGGER_NAME IN ('tr_tournament_management_audit_no_update','tr_tournament_management_audit_no_delete'))");
        require(
                tables.isEmpty() && triggers.isEmpty(),
                "Conflicting V6 objects; STOP without repair");
    }

    private static List<String> names(String s) {
        return Arrays.stream(s.split(",")).map(String::strip).toList();
    }

    static String expression(String sql, int start) {
        int depth = 0;
        boolean quote = false;
        for (int i = start; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (c == '\'') quote = !quote;
            if (!quote) {
                if (c == '(') depth++;
                if (c == ')' && --depth == 0) return sql.substring(start + 1, i);
            }
        }
        throw new IllegalStateException("Malformed V6 constraint");
    }

    private static Object value(Map<String, Object> row, String key) {
        return row.entrySet().stream()
                .filter(e -> e.getKey().equalsIgnoreCase(key))
                .map(Map.Entry::getValue)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private static String text(Map<String, Object> row, String key) {
        var v = value(row, key);
        return v == null ? "" : v.toString();
    }

    private static long number(Map<String, Object> row, String key) {
        var v = value(row, key);
        return Boolean.TRUE.equals(v) ? 1 : v instanceof Number n ? n.longValue() : Long.MIN_VALUE;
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
        require(found.size() == 1, "V6 required metadata missing or ambiguous");
        return found.getFirst();
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }
}
