package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;

class TournamentSchemaVerifierTest {
    final String schema = "sporthub_dev_hoang";
    SortedMap<String, String> sources = RuntimeMigrationManifest.load(new MockEnvironment());
    Map<String, List<Map<String, Object>>> data;

    static Map<String, Object> row(Object... pairs) {
        var r = new HashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) r.put((String) pairs[i], pairs[i + 1]);
        return r;
    }

    @BeforeEach
    void setup() {
        data = fixture(sources, schema);
    }

    static Map<String, List<Map<String, Object>>> fixture(
            SortedMap<String, String> sources, String schema) {
        var data = new HashMap<String, List<Map<String, Object>>>();
        data.put(
                "identity",
                new ArrayList<>(
                        List.of(
                                row(
                                        "db",
                                        schema,
                                        "fk",
                                        1,
                                        "uk",
                                        1,
                                        "mode",
                                        "STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION"))));
        var history = new ArrayList<Map<String, Object>>();
        int version = 0;
        for (var e : sources.entrySet())
            history.add(
                    row(
                            "version",
                            "" + (++version),
                            "script",
                            e.getKey(),
                            "checksum",
                            MembershipMigrationManifest.checksum(e.getKey(), e.getValue()),
                            "success",
                            true,
                            "type",
                            "SQL"));
        data.put("history", history);
        data.put(
                "parents",
                new ArrayList<>(
                        List.of(
                                row(
                                        "TABLE_NAME",
                                        "users",
                                        "COLUMN_TYPE",
                                        "bigint",
                                        "IS_NULLABLE",
                                        "NO",
                                        "COLUMN_KEY",
                                        "PRI"),
                                row(
                                        "TABLE_NAME",
                                        "tournaments",
                                        "COLUMN_TYPE",
                                        "bigint",
                                        "IS_NULLABLE",
                                        "NO",
                                        "COLUMN_KEY",
                                        "PRI"))));
        String state = "tournament_management_state", commands = "tournament_management_commands";
        data.put(
                "tables",
                new ArrayList<>(
                        List.of(
                                row(
                                        "TABLE_NAME",
                                        state,
                                        "ENGINE",
                                        "InnoDB",
                                        "TABLE_COLLATION",
                                        "utf8mb4_0900_ai_ci"),
                                row(
                                        "TABLE_NAME",
                                        commands,
                                        "ENGINE",
                                        "InnoDB",
                                        "TABLE_COLLATION",
                                        "utf8mb4_0900_ai_ci"))));
        var columns = new ArrayList<Map<String, Object>>();
        columns(
                columns,
                state,
                "tournament_id:bigint,version:bigint,four_team_mode:varchar(20),twelve_team_mode:varchar(20),has_final:tinyint(1),has_third_place:tinyint(1),tie_breaker:varchar(20),cancellation_reason:varchar(500)?");
        columns(
                columns,
                commands,
                "command_id:char(36),tournament_id:bigint,actor_user_id:bigint,operation:varchar(10),fingerprint:char(64),expected_version:bigint,resulting_version:bigint,reason:varchar(500)?,occurred_at:datetime(6),receipt_json:json");
        data.put("columns", columns);
        data.put(
                "keys",
                new ArrayList<>(
                        List.of(
                                key(state, "PRIMARY", "tournament_id", 1),
                                key(commands, "PRIMARY", "command_id", 1),
                                key(
                                        commands,
                                        "uk_tournament_management_version",
                                        "tournament_id",
                                        1),
                                key(
                                        commands,
                                        "uk_tournament_management_version",
                                        "resulting_version",
                                        2))));
        data.put(
                "fks",
                new ArrayList<>(
                        List.of(
                                fk(
                                        state,
                                        "fk_tournament_management_state",
                                        "tournament_id",
                                        "tournaments"),
                                fk(
                                        commands,
                                        "fk_tournament_management_command",
                                        "tournament_id",
                                        "tournaments"),
                                fk(
                                        commands,
                                        "fk_tournament_management_actor",
                                        "actor_user_id",
                                        "users"))));
        String sql = sources.get(RuntimeMigrationManifest.SCRIPT);
        var checks = new ArrayList<Map<String, Object>>();
        var ck = Pattern.compile("(?is)CONSTRAINT (\\w+) CHECK\\s*\\(").matcher(sql);
        while (ck.find())
            checks.add(
                    row(
                            "TABLE_NAME",
                            ck.start() < sql.indexOf("CREATE TABLE tournament_management_commands")
                                    ? state
                                    : commands,
                            "CONSTRAINT_NAME",
                            ck.group(1),
                            "ENFORCED",
                            "YES",
                            "CHECK_CLAUSE",
                            TournamentSchemaVerifier.expression(sql, ck.end() - 1)));
        data.put("checks", checks);
        var triggers = new ArrayList<Map<String, Object>>();
        var tr =
                Pattern.compile(
                                "(?is)CREATE TRIGGER (\\w+) BEFORE (UPDATE|DELETE) ON (\\w+) FOR EACH ROW\\s*(.*?)\\$\\$")
                        .matcher(sql);
        while (tr.find())
            triggers.add(
                    row(
                            "TRIGGER_NAME",
                            tr.group(1),
                            "EVENT_MANIPULATION",
                            tr.group(2),
                            "EVENT_OBJECT_TABLE",
                            tr.group(3),
                            "ACTION_TIMING",
                            "BEFORE",
                            "ACTION_STATEMENT",
                            tr.group(4)));
        data.put("triggers", triggers);
        return data;
    }

    static void columns(List<Map<String, Object>> rows, String table, String spec) {
        for (var field : spec.split(",")) {
            String[] pair = field.split(":");
            boolean nullable = pair[1].endsWith("?");
            String type = pair[1].replace("?", "");
            rows.add(
                    row(
                            "TABLE_NAME",
                            table,
                            "COLUMN_NAME",
                            pair[0],
                            "COLUMN_TYPE",
                            type,
                            "IS_NULLABLE",
                            nullable ? "YES" : "NO",
                            "DATETIME_PRECISION",
                            type.equals("datetime(6)") ? 6 : 0,
                            "EXTRA",
                            "",
                            "COLLATION_NAME",
                            Set.of("command_id", "fingerprint").contains(pair[0])
                                    ? "ascii_bin"
                                    : "utf8mb4_0900_ai_ci"));
        }
    }

    static Map<String, Object> key(String table, String name, String column, int position) {
        return row(
                "TABLE_NAME",
                table,
                "INDEX_NAME",
                name,
                "COLUMN_NAME",
                column,
                "SEQ_IN_INDEX",
                position,
                "SUB_PART",
                null,
                "EXPRESSION",
                null,
                "INDEX_TYPE",
                "BTREE",
                "IS_VISIBLE",
                "YES");
    }

    static Map<String, Object> fk(String table, String name, String column, String parent) {
        return row(
                "TABLE_NAME",
                table,
                "CONSTRAINT_NAME",
                name,
                "COLUMN_NAME",
                column,
                "REFERENCED_TABLE_NAME",
                parent,
                "REFERENCED_COLUMN_NAME",
                "id",
                "UPDATE_RULE",
                "RESTRICT",
                "DELETE_RULE",
                "RESTRICT");
    }

    static List<Map<String, Object>> query(
            String sql, Map<String, List<Map<String, Object>>> data) {
        if (sql.startsWith("SELECT DATABASE()")) return data.get("identity");
        if (sql.contains("flyway_schema_history")) return data.get("history");
        if (sql.contains("COLUMN_KEY")) return data.get("parents");
        if (sql.contains("information_schema.TABLES")) return data.get("tables");
        if (sql.contains("information_schema.COLUMNS")) return data.get("columns");
        if (sql.contains("information_schema.STATISTICS")) return data.get("keys");
        if (sql.contains("information_schema.KEY_COLUMN_USAGE")) return data.get("fks");
        if (sql.contains("information_schema.TABLE_CONSTRAINTS")) return data.get("checks");
        if (sql.contains("information_schema.TRIGGERS")) return data.get("triggers");
        throw new AssertionError(sql);
    }

    void verify() {
        TournamentSchemaVerifier.verify(sql -> query(sql, data), sources, schema);
    }

    @Test
    void completeMetadataPassesWithMysqlDisplayParenthesesAndBinaryCasts() {
        for (var ck : data.get("checks")) {
            String expression = (String) ck.get("CHECK_CLAUSE");
            expression =
                    expression.replaceAll("(?i)BINARY (\\w+)", "cast(`$1` as char charset binary)");
            ck.put("CHECK_CLAUSE", "((" + expression + "))");
        }
        assertDoesNotThrow(this::verify);
    }

    @Test
    void everyMissingMetadataCategoryFailsClosed() {
        for (String category :
                List.of("tables", "parents", "columns", "keys", "fks", "checks", "triggers")) {
            var saved = data.put(category, List.of());
            assertThrows(IllegalStateException.class, this::verify, category);
            data.put(category, saved);
        }
    }

    @Test
    void alteredCheckOrUnenforcedCheckRejects() {
        var check = data.get("checks").getFirst();
        var original = check.put("CHECK_CLAUSE", "1=1");
        assertThrows(IllegalStateException.class, this::verify);
        check.put("CHECK_CLAUSE", original);
        check.put("ENFORCED", "NO");
        assertThrows(IllegalStateException.class, this::verify);
    }

    @Test
    void auditTriggerBodyEventAndExtraTriggerReject() {
        var trigger = data.get("triggers").getFirst();
        var body = trigger.put("ACTION_STATEMENT", "BEGIN END");
        assertThrows(IllegalStateException.class, this::verify);
        trigger.put("ACTION_STATEMENT", body);
        trigger.put("EVENT_MANIPULATION", "INSERT");
        assertThrows(IllegalStateException.class, this::verify);
        trigger.put("EVENT_MANIPULATION", "UPDATE");
        data.get("triggers").add(row("TRIGGER_NAME", "unexpected"));
        assertThrows(IllegalStateException.class, this::verify);
    }

    @Test
    void wrongFkDeleteRulePrefixUniqueAndColumnCollationReject() {
        var fk = data.get("fks").getFirst();
        fk.put("DELETE_RULE", "CASCADE");
        assertThrows(IllegalStateException.class, this::verify);
        fk.put("DELETE_RULE", "RESTRICT");
        var key = data.get("keys").getFirst();
        key.put("SUB_PART", 8);
        assertThrows(IllegalStateException.class, this::verify);
        key.put("SUB_PART", null);
        data.get("columns").stream()
                .filter(r -> "command_id".equals(r.get("COLUMN_NAME")))
                .findFirst()
                .orElseThrow()
                .put("COLLATION_NAME", "ascii_general_ci");
        assertThrows(IllegalStateException.class, this::verify);
    }

    @Test
    void badHistorySourceSessionAndTargetRejectWithoutWrites() {
        data.get("history").getLast().put("checksum", 0);
        assertThrows(IllegalStateException.class, this::verify);
        setup();
        data.get("identity").getFirst().put("fk", 0);
        assertThrows(IllegalStateException.class, this::verify);
        setup();
        data.get("identity").getFirst().put("db", "sporthub_demo_acceptance_2026");
        assertThrows(IllegalStateException.class, this::verify);
        setup();
        var changed = new TreeMap<>(sources);
        changed.put(
                RuntimeMigrationManifest.SCRIPT,
                sources.get(RuntimeMigrationManifest.SCRIPT) + "-- drift");
        assertThrows(
                IllegalStateException.class,
                () -> TournamentSchemaVerifier.verify(sql -> query(sql, data), changed, schema));
    }

    @Test
    void missingHistoryV6AndPendingPartialHistoryReject() {
        data.get("history").removeLast();
        assertThrows(IllegalStateException.class, this::verify);
        setup();
        data.get("history").getLast().put("success", false);
        assertThrows(IllegalStateException.class, this::verify);
    }

    @Test
    void collisionPreflightRejectsTablesViewsAndTriggers() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentSchemaVerifier.requireNoObjects(
                                sql -> List.of(row("TABLE_NAME", "collision"))));
        assertDoesNotThrow(() -> TournamentSchemaVerifier.requireNoObjects(sql -> List.of()));
    }

    @Test
    void defaultNonDevVerifierRejectsBeforeJdbc() {
        var jdbc = mock(JdbcTemplate.class);
        assertThrows(
                IllegalStateException.class,
                () -> new TournamentSchemaVerifier(jdbc, new MockEnvironment()).verify());
        verifyNoInteractions(jdbc);
    }

    @Test
    void membershipVerifierAcceptsSixOnlyAfterBothSetsOfObjectsAreVerified() {
        var member = new MembershipIndependentRuntimeTest();
        var memberData = member.metadataFixture(sources);
        Function<String, List<Map<String, Object>>> combined =
                sql ->
                        sql.contains("tournament_management_")
                                        || sql.startsWith("SELECT DATABASE()")
                                        || sql.contains("COLUMN_KEY")
                                ? query(sql, data)
                                : member.metadataQuery(sql, memberData);
        var env =
                new PortableDevelopmentGuardTest()
                        .env()
                        .withProperty(
                                "spring.datasource.url", "jdbc:mysql://localhost:3306/" + schema);
        var view = new HashMap<>(memberData.get("view").getFirst());
        view.put("DEFINER", "root@localhost");
        memberData.put("view", List.of(view));
        Function<String, List<Map<String, Object>>> dev =
                sql ->
                        sql.startsWith("SELECT CURRENT_USER")
                                ? List.of(row("principal", "root@localhost", "roles", "NONE"))
                                : sql.startsWith("SHOW GRANTS")
                                        ? List.of(
                                                row(
                                                        "grant",
                                                        "GRANT ALL PRIVILEGES ON *.* TO 'root'@'localhost'"))
                                        : combined.apply(sql);
        assertDoesNotThrow(() -> MembershipSchemaVerifier.verifyDevelopment(env, dev, sources));
        data.get("triggers").clear();
        assertThrows(
                IllegalStateException.class,
                () -> MembershipSchemaVerifier.verifyDevelopment(env, dev, sources));
    }
}
