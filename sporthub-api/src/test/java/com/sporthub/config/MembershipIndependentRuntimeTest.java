package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.core.io.DefaultResourceLoader;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.database.mysql.MySQLParser;

class MembershipIndependentRuntimeTest {
    MockEnvironment approved() {
        var env =
                new MockEnvironment()
                        .withProperty("sporthub.team.membership.rollout-approved", "true")
                        .withProperty(
                                "sporthub.team.membership.approved-migration-sha256",
                                MembershipMigrationManifest.SHA256)
                        .withProperty(
                                "sporthub.team.membership.migration-file",
                                Path.of(
                                                "../docs/database/drafts/team-membership-only/V5__team_membership.READY-FOR-REVIEW.sql")
                                        .toAbsolutePath()
                                        .normalize()
                                        .toString());
        env.setActiveProfiles("local-e2e");
        return env;
    }

    @Test
    void exactManagedTypesAddsOnlyTwoMembershipEntities() {
        var types = TeamMembershipConfiguration.membershipManagedTypes(new DefaultResourceLoader());
        var extra =
                types.getManagedClassNames().stream()
                        .filter(n -> n.startsWith("com.sporthubrank."))
                        .toList();
        assertEquals(
                Set.of(
                        "com.sporthubrank.persistence.TeamMembershipEntity",
                        "com.sporthubrank.persistence.TeamMembershipAuditEntity"),
                new HashSet<>(extra));
        assertTrue(types.getManagedClassNames().contains("com.sporthub.entity.Team"));
    }

    @Test
    void flagsAloneCannotAuthorizeAndSeasonEnablementRejects() {
        var env =
                new MockEnvironment()
                        .withProperty("sporthub.team.membership.rollout-approved", "true");
        assertThrows(
                IllegalStateException.class, () -> TeamMembershipRuntimePrerequisites.verify(env));
        var ok = approved();
        assertDoesNotThrow(() -> TeamMembershipRuntimePrerequisites.verify(ok));
        ok.setProperty("sporthub.rank.seasons.enabled", "true");
        assertThrows(
                IllegalStateException.class, () -> TeamMembershipRuntimePrerequisites.verify(ok));
    }

    @Test
    void manifestPinsOriginalFourAndMembershipOnlyCandidateAndParser() {
        var sources = MembershipMigrationManifest.load(approved());
        assertEquals(5, sources.size());
        String sql = sources.get(MembershipMigrationManifest.SCRIPT);
        assertFalse(sql.contains("rank_seasons"));
        assertFalse(sql.contains("CREATE TABLE tournament"));
        var config = new ClassicConfiguration();
        config.setPlaceholderReplacement(false);
        int count = 0;
        try (var statements =
                new MySQLParser(config, new ParsingContext())
                        .parse(
                                MembershipMigrationManifest.resource(
                                        MembershipMigrationManifest.SCRIPT, sql))) {
            while (statements.hasNext()) {
                assertFalse(statements.next().getSql().contains("DELIMITER"));
                count++;
            }
        }
        assertEquals(9, count);
        assertTrue(sql.contains("uk_membership_audit_command"));
        assertTrue(sql.contains("tr_membership_audit_no_delete"));
    }

    @Test
    void missingHistoryFailsBeforeSchemaPrivilegesOrOtherMetadata() {
        var sources = MembershipMigrationManifest.load(approved());
        var queries = new ArrayList<String>();
        var failure =
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                MembershipSchemaVerifier.verify(
                                        sql -> {
                                            queries.add(sql);
                                            return List.of();
                                        },
                                        sources));
        assertEquals("Exact approved migration history required", failure.getMessage());
        assertEquals(1, queries.size());
    }

    @Test
    void validHistoryButMissingTablesFailsClosed() {
        var sources = MembershipMigrationManifest.load(approved());
        var history = new ArrayList<Map<String, Object>>();
        int i = 0;
        for (var e : sources.entrySet())
            history.add(
                    Map.of(
                            "version",
                            "" + (++i),
                            "script",
                            e.getKey(),
                            "checksum",
                            MembershipMigrationManifest.checksum(e.getKey(), e.getValue()),
                            "success",
                            true,
                            "type",
                            "SQL"));
        var failure =
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                MembershipSchemaVerifier.verify(
                                        sql -> {
                                            if (sql.contains("flyway_schema_history"))
                                                return history;
                                            if (sql.startsWith("SELECT CURRENT_USER"))
                                                return List.of(
                                                        Map.of(
                                                                "principal",
                                                                "runtime@localhost",
                                                                "roles",
                                                                "NONE"));
                                            if (sql.startsWith("SHOW GRANTS"))
                                                return runtimeGrants();
                                            if (sql.contains("information_schema.TABLES"))
                                                return List.of();
                                            throw new AssertionError("Unexpected query");
                                        },
                                        sources));
        assertEquals("Membership tables missing", failure.getMessage());
    }

    @Test
    void alteredChecksumFailsClosed() {
        var sources = MembershipMigrationManifest.load(approved());
        var history = new ArrayList<Map<String, Object>>();
        int i = 0;
        for (var entry : sources.entrySet())
            history.add(
                    Map.of(
                            "version",
                            "" + (++i),
                            "script",
                            entry.getKey(),
                            "checksum",
                            0,
                            "success",
                            true,
                            "type",
                            "SQL"));
        assertEquals(
                "Migration history rejected",
                assertThrows(
                                IllegalStateException.class,
                                () -> MembershipSchemaVerifier.verify(sql -> history, sources))
                        .getMessage());
    }

    @Test
    void unsafeRuntimeGrantRejectsBeforeMembershipMetadata() {
        var sources = MembershipMigrationManifest.load(approved());
        var history = new ArrayList<Map<String, Object>>();
        int i = 0;
        for (var entry : sources.entrySet())
            history.add(
                    Map.of(
                            "version",
                            "" + (++i),
                            "script",
                            entry.getKey(),
                            "checksum",
                            MembershipMigrationManifest.checksum(entry.getKey(), entry.getValue()),
                            "success",
                            true,
                            "type",
                            "SQL"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        MembershipSchemaVerifier.verify(
                                sql -> {
                                    if (sql.contains("flyway_schema_history")) return history;
                                    if (sql.startsWith("SELECT CURRENT_USER"))
                                        return List.of(
                                                Map.of(
                                                        "principal",
                                                        "runtime@localhost",
                                                        "roles",
                                                        "NONE"));
                                    if (sql.startsWith("SHOW GRANTS"))
                                        return List.of(
                                                Map.of(
                                                        "grant",
                                                        "GRANT ALL PRIVILEGES ON *.* TO 'runtime'@'localhost'"));
                                    throw new AssertionError(
                                            "Unexpected metadata after unsafe grant");
                                },
                                sources));
    }

    static List<Map<String, Object>> runtimeGrants() {
        return List.of(
                Map.of(
                        "grant",
                        "GRANT SELECT ON sporthub\\_demo\\_acceptance\\_2026.* TO 'runtime'@'localhost'"),
                Map.of(
                        "grant",
                        "GRANT UPDATE ON sporthub_demo_acceptance_2026.sports TO 'runtime'@'localhost'"),
                Map.of(
                        "grant",
                        "GRANT UPDATE ON sporthub_demo_acceptance_2026.users TO 'runtime'@'localhost'"),
                Map.of(
                        "grant",
                        "GRANT UPDATE ON sporthub_demo_acceptance_2026.teams TO 'runtime'@'localhost'"),
                Map.of(
                        "grant",
                        "GRANT INSERT, UPDATE ON sporthub_demo_acceptance_2026.team_members TO 'runtime'@'localhost'"),
                Map.of(
                        "grant",
                        "GRANT INSERT ON sporthub_demo_acceptance_2026.team_membership_audits TO 'runtime'@'localhost'"),
                Map.of(
                        "grant",
                        "GRANT SHOW VIEW ON sporthub_demo_acceptance_2026.team_membership_schema_triggers TO 'runtime'@'localhost'"));
    }

    @Test
    void checkNormalizationAcceptsMysqlParenthesesButRejectsChangedGrouping() {
        assertEquals(
                MembershipSchemaVerifier.checkExpression(
                        "version > 0 AND BINARY status IN ('ACTIVE','LEFT')"),
                MembershipSchemaVerifier.checkExpression(
                        "((version > 0) AND (CAST(status AS CHAR CHARSET binary) IN (_utf8mb4'ACTIVE',_utf8mb4'LEFT')))"));
        assertNotEquals(
                MembershipSchemaVerifier.checkExpression("a = 1 AND (b = 2 OR c = 3)"),
                MembershipSchemaVerifier.checkExpression("(a = 1 AND b = 2) OR c = 3"));
        assertNotEquals(
                MembershipSchemaVerifier.canonical("IF a AND (b OR c) THEN"),
                MembershipSchemaVerifier.canonical("IF (a AND b) OR c THEN"));
    }

    @Test
    void allCandidateChecksAreParsedByClosedGrammar() {
        String sql =
                MembershipMigrationManifest.load(approved())
                        .get(MembershipMigrationManifest.SCRIPT);
        var matcher =
                java.util.regex.Pattern.compile("(?is)CONSTRAINT (\\w+) CHECK\\s*\\(").matcher(sql);
        int count = 0;
        while (matcher.find()) {
            int start = matcher.end(), depth = 1, i = start;
            boolean quote = false;
            for (; i < sql.length(); i++) {
                char c = sql.charAt(i);
                if (c == '\'') quote = !quote;
                if (!quote) {
                    if (c == '(') depth++;
                    if (c == ')' && --depth == 0) break;
                }
            }
            String clause = sql.substring(start, i);
            assertFalse(
                    MembershipSchemaVerifier.checkExpression(clause).isBlank(), matcher.group(1));
            count++;
        }
        assertEquals(12, count);
    }

    @Test
    void metadataViewScopeNormalizationRetainsRequestedTablesAndSchema() {
        String a =
                "SELECT t.TRIGGER_NAME AS TRIGGER_NAME FROM information_schema.TRIGGERS AS t WHERE t.TRIGGER_SCHEMA = 'sporthub_demo_acceptance_2026' AND t.EVENT_OBJECT_TABLE IN ('team_members','team_membership_audits')";
        String b =
                "select t.TRIGGER_NAME AS TRIGGER_NAME from information_schema.TRIGGERS t where ((t.TRIGGER_SCHEMA = _utf8mb3'sporthub_demo_acceptance_2026') and (t.EVENT_OBJECT_TABLE in (_utf8mb3'team_members',_utf8mb3'team_membership_audits')))";
        assertEquals(
                MembershipSchemaVerifier.viewDefinition(a),
                MembershipSchemaVerifier.viewDefinition(b));
        assertNotEquals(
                MembershipSchemaVerifier.viewDefinition(a),
                MembershipSchemaVerifier.viewDefinition(
                        a.replace("sporthub_demo_acceptance_2026", "another_schema")));
    }

    @Test
    void coreBootstrapAllowsOnlyExplicitMembershipApprovalWithoutSeason() {
        var env =
                approved()
                        .withProperty("sporthub.team.membership.enabled", "true")
                        .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                        .withProperty("spring.flyway.enabled", "true")
                        .withProperty(
                                "spring.datasource.url",
                                "jdbc:mysql://localhost:3306/sporthub_demo_acceptance_2026");
        assertDoesNotThrow(() -> LocalDevelopmentTargetGuard.configured(env));
        env.setProperty("sporthub.team.membership.approved-migration-sha256", "wrong");
        assertThrows(
                IllegalStateException.class, () -> LocalDevelopmentTargetGuard.configured(env));
    }

    Map<String, List<Map<String, Object>>> metadataFixture(SortedMap<String, String> sources) {
        var result = new HashMap<String, List<Map<String, Object>>>();
        var history = new ArrayList<Map<String, Object>>();
        int version = 0;
        for (var e : sources.entrySet())
            history.add(
                    Map.of(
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
        result.put("history", history);
        result.put(
                "tables",
                List.of(
                        Map.of(
                                "TABLE_NAME",
                                "team_members",
                                "ENGINE",
                                "InnoDB",
                                "TABLE_COLLATION",
                                "utf8mb4_0900_ai_ci"),
                        Map.of(
                                "TABLE_NAME",
                                "team_membership_audits",
                                "ENGINE",
                                "InnoDB",
                                "TABLE_COLLATION",
                                "utf8mb4_0900_ai_ci")));
        var columns = new ArrayList<Map<String, Object>>();
        addColumns(
                columns,
                "team_members",
                "id:bigint,team_id:bigint,user_id:bigint,team_role:varchar(50),status:varchar(30),invited_by_user_id:bigint,invited_at:datetime(6),accepted_by_user_id:bigint?,accepted_at:datetime(6)?,invitation_generation:bigint,version:bigint");
        addColumns(
                columns,
                "team_membership_audits",
                "id:bigint,team_member_id:bigint,team_id:bigint,subject_user_id:bigint,actor_user_id:bigint,event:varchar(20),command_id:varchar(100),command_fingerprint:varchar(64),previous_generation:bigint,new_generation:bigint,expected_version:bigint,new_version:bigint,previous_status:varchar(30)?,new_status:varchar(30),invited_by_user_id:bigint,invited_at:datetime(6),accepted_by_user_id:bigint?,accepted_at:datetime(6)?,occurred_at:datetime(6),reason:varchar(500)?");
        result.put("columns", columns);
        var keys = new ArrayList<Map<String, Object>>();
        addKey(keys, "team_members", "PRIMARY", "id");
        addKey(keys, "team_members", "uk_team_member_user", "team_id,user_id");
        addKey(keys, "team_members", "uk_team_member_identity", "id,team_id,user_id");
        addKey(keys, "team_membership_audits", "PRIMARY", "id");
        addKey(keys, "team_membership_audits", "uk_membership_audit_command", "command_id");
        addKey(
                keys,
                "team_membership_audits",
                "uk_membership_audit_version",
                "team_member_id,new_version");
        result.put("keys", keys);
        var fks = new ArrayList<Map<String, Object>>();
        addFk(fks, "team_members", "fk_team_member_team", "team_id", "teams", "id");
        addFk(fks, "team_members", "fk_team_member_user", "user_id", "users", "id");
        addFk(fks, "team_members", "fk_team_member_inviter", "invited_by_user_id", "users", "id");
        addFk(fks, "team_members", "fk_team_member_acceptor", "accepted_by_user_id", "users", "id");
        addFk(
                fks,
                "team_membership_audits",
                "fk_membership_audit_identity",
                "team_member_id,team_id,subject_user_id",
                "team_members",
                "id,team_id,user_id");
        addFk(
                fks,
                "team_membership_audits",
                "fk_membership_audit_actor",
                "actor_user_id",
                "users",
                "id");
        addFk(
                fks,
                "team_membership_audits",
                "fk_membership_audit_inviter",
                "invited_by_user_id",
                "users",
                "id");
        addFk(
                fks,
                "team_membership_audits",
                "fk_membership_audit_acceptor",
                "accepted_by_user_id",
                "users",
                "id");
        result.put("fks", fks);
        String sql = sources.get(MembershipMigrationManifest.SCRIPT);
        var checks = new ArrayList<Map<String, Object>>();
        var ck =
                java.util.regex.Pattern.compile("(?is)CONSTRAINT (\\w+) CHECK\\s*\\(").matcher(sql);
        while (ck.find()) {
            int start = ck.end(), depth = 1, end = start;
            boolean quote = false;
            for (; end < sql.length(); end++) {
                char c = sql.charAt(end);
                if (c == '\'') quote = !quote;
                if (!quote) {
                    if (c == '(') depth++;
                    if (c == ')' && --depth == 0) break;
                }
            }
            checks.add(
                    new HashMap<>(
                            Map.of(
                                    "TABLE_NAME",
                                    ck.start() < sql.indexOf("CREATE TABLE team_membership_audits")
                                            ? "team_members"
                                            : "team_membership_audits",
                                    "CONSTRAINT_NAME",
                                    ck.group(1),
                                    "ENFORCED",
                                    "YES",
                                    "CHECK_CLAUSE",
                                    sql.substring(start, end))));
        }
        result.put("checks", checks);
        var triggers = new ArrayList<Map<String, Object>>();
        var tr =
                java.util.regex.Pattern.compile(
                                "(?is)CREATE TRIGGER (\\w+) BEFORE (INSERT|UPDATE|DELETE) ON (\\w+) FOR EACH ROW\\s*(.*?)\\$\\$")
                        .matcher(sql);
        while (tr.find())
            triggers.add(
                    new HashMap<>(
                            Map.of(
                                    "TRIGGER_NAME",
                                    tr.group(1),
                                    "EVENT_MANIPULATION",
                                    tr.group(2),
                                    "EVENT_OBJECT_TABLE",
                                    tr.group(3),
                                    "ACTION_TIMING",
                                    "BEFORE",
                                    "ACTION_STATEMENT",
                                    tr.group(4))));
        result.put("triggers", triggers);
        int view = sql.indexOf("CREATE SQL SECURITY DEFINER VIEW");
        result.put(
                "view",
                List.of(
                        Map.of(
                                "VIEW_DEFINITION",
                                sql.substring(sql.indexOf("SELECT ", view), sql.indexOf(';', view)),
                                "SECURITY_TYPE",
                                "DEFINER",
                                "DEFINER",
                                "migrator@localhost")));
        return result;
    }

    static void addColumns(List<Map<String, Object>> rows, String table, String specification) {
        for (String field : specification.split(",")) {
            String[] f = field.split(":");
            boolean nullable = f[1].endsWith("?");
            String type = f[1].replace("?", "");
            rows.add(
                    Map.of(
                            "TABLE_NAME",
                            table,
                            "COLUMN_NAME",
                            f[0],
                            "COLUMN_TYPE",
                            type,
                            "IS_NULLABLE",
                            nullable ? "YES" : "NO",
                            "DATETIME_PRECISION",
                            type.startsWith("datetime") ? 6 : 0,
                            "EXTRA",
                            f[0].equals("id") ? "auto_increment" : "",
                            "COLLATION_NAME",
                            f[0].startsWith("command_") ? "ascii_bin" : "utf8mb4_0900_ai_ci"));
        }
    }

    static void addKey(List<Map<String, Object>> rows, String table, String name, String fields) {
        for (String field : fields.split(","))
            rows.add(Map.of("TABLE_NAME", table, "INDEX_NAME", name, "COLUMN_NAME", field));
    }

    static void addFk(
            List<Map<String, Object>> rows,
            String table,
            String name,
            String fields,
            String parent,
            String parentFields) {
        String[] a = fields.split(","), b = parentFields.split(",");
        for (int i = 0; i < a.length; i++)
            rows.add(
                    Map.of(
                            "TABLE_NAME",
                            table,
                            "CONSTRAINT_NAME",
                            name,
                            "COLUMN_NAME",
                            a[i],
                            "REFERENCED_TABLE_NAME",
                            parent,
                            "REFERENCED_COLUMN_NAME",
                            b[i],
                            "UPDATE_RULE",
                            "RESTRICT",
                            "DELETE_RULE",
                            "RESTRICT"));
    }

    List<Map<String, Object>> metadataQuery(
            String sql, Map<String, List<Map<String, Object>>> data) {
        if (sql.contains("flyway_schema_history")) return data.get("history");
        if (sql.startsWith("SELECT CURRENT_USER"))
            return List.of(Map.of("principal", "runtime@localhost", "roles", "NONE"));
        if (sql.startsWith("SHOW GRANTS")) return runtimeGrants();
        if (sql.contains("information_schema.TABLES")) return data.get("tables");
        if (sql.contains("information_schema.COLUMNS")) return data.get("columns");
        if (sql.contains("information_schema.STATISTICS")) return data.get("keys");
        if (sql.contains("information_schema.KEY_COLUMN_USAGE")) return data.get("fks");
        if (sql.contains("information_schema.TABLE_CONSTRAINTS")) return data.get("checks");
        if (sql.contains("information_schema.VIEWS")) return data.get("view");
        if (sql.contains("FROM team_membership_schema_triggers")) return data.get("triggers");
        throw new AssertionError("Unexpected metadata query");
    }

    @Test
    void completeSyntheticMetadataPassesButChangedAuditTriggerOrCheckRejects() {
        var sources = MembershipMigrationManifest.load(approved());
        var data = metadataFixture(sources);
        assertDoesNotThrow(
                () -> MembershipSchemaVerifier.verify(sql -> metadataQuery(sql, data), sources));
        var first = data.get("triggers").getFirst();
        Object original = first.put("ACTION_STATEMENT", "BEGIN END");
        assertThrows(
                IllegalStateException.class,
                () -> MembershipSchemaVerifier.verify(sql -> metadataQuery(sql, data), sources));
        first.put("ACTION_STATEMENT", original);
        data.get("checks").getFirst().put("CHECK_CLAUSE", "1=1");
        assertThrows(
                IllegalStateException.class,
                () -> MembershipSchemaVerifier.verify(sql -> metadataQuery(sql, data), sources));
    }

    static Map<String, String> exportedMysqlChecks() {
        return Map.ofEntries(
                Map.entry(
                        "ck_team_member_active_proof",
                        "((cast(`status` as char charset binary) <> _utf8mb4\\'ACTIVE\\') or ((`accepted_by_user_id` is not null) and (`accepted_at` is not null)))"),
                Map.entry(
                        "ck_membership_status",
                        "(cast(`status` as char charset binary) in (_utf8mb4\\'INVITED\\',_utf8mb4\\'ACTIVE\\',_utf8mb4\\'DECLINED\\',_utf8mb4\\'CANCELLED\\',_utf8mb4\\'LEFT\\',_utf8mb4\\'REMOVED\\'))"),
                Map.entry(
                        "ck_membership_state_acceptance",
                        "(((cast(`status` as char charset binary) in (_utf8mb4\\'INVITED\\',_utf8mb4\\'DECLINED\\',_utf8mb4\\'CANCELLED\\')) and (`accepted_at` is null) and (`accepted_by_user_id` is null)) or ((cast(`status` as char charset binary) in (_utf8mb4\\'ACTIVE\\',_utf8mb4\\'LEFT\\',_utf8mb4\\'REMOVED\\')) and (`accepted_at` is not null) and (`accepted_by_user_id` is not null)))"),
                Map.entry(
                        "ck_membership_audit_command",
                        "((char_length(trim(`command_id`)) > 0) and regexp_like(`command_fingerprint`,_utf8mb4\\'^[0-9A-F]{64}$\\',_utf8mb4\\'c\\'))"));
    }

    @Test
    void ownerExportedStringChecksMatchPinnedV5WithAllOtherChecksStillVerified() {
        var sources = MembershipMigrationManifest.load(approved());
        var data = metadataFixture(sources);
        var exported = exportedMysqlChecks();
        assertEquals(12, data.get("checks").size());
        int replaced = 0;
        for (var row : data.get("checks")) {
            String actual = exported.get(String.valueOf(row.get("CONSTRAINT_NAME")));
            if (actual != null) {
                row.put("CHECK_CLAUSE", actual);
                replaced++;
            }
        }
        assertEquals(4, replaced);
        assertDoesNotThrow(
                () -> MembershipSchemaVerifier.verify(sql -> metadataQuery(sql, data), sources));
    }

    @Test
    void escapedMetadataStillRejectsChangedStatusesRegexAndBooleanSemantics() {
        var sources = MembershipMigrationManifest.load(approved());
        var data = metadataFixture(sources);
        var exported = exportedMysqlChecks();
        for (var row : data.get("checks")) {
            String actual = exported.get(String.valueOf(row.get("CONSTRAINT_NAME")));
            if (actual != null) row.put("CHECK_CLAUSE", actual);
        }
        for (String name :
                List.of(
                        "ck_membership_status",
                        "ck_membership_audit_command",
                        "ck_membership_state_acceptance")) {
            var row =
                    data.get("checks").stream()
                            .filter(r -> name.equals(r.get("CONSTRAINT_NAME")))
                            .findFirst()
                            .orElseThrow();
            String original = (String) row.get("CHECK_CLAUSE");
            row.put(
                    "CHECK_CLAUSE",
                    original.replace("ACTIVE", "active")
                            .replace("{64}", "{63}")
                            .replace(" and ", " or "));
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            MembershipSchemaVerifier.verify(
                                    sql -> metadataQuery(sql, data), sources));
            row.put("CHECK_CLAUSE", original);
        }
    }

    @Test
    void malformedOrUnboundedEscapesRemainUnsupported() {
        String slash = String.valueOf((char) 92);
        for (String expression :
                List.of(
                        "status = " + slash + "'ACTIVE" + slash + "'",
                        "status = _utf8mb4" + slash + "'ACTIVE",
                        "version > 0 @",
                        "status = _utf8mb4" + slash + "'AC" + slash + "TIVE" + slash + "'")) {
            assertThrows(
                    IllegalStateException.class,
                    () -> MembershipSchemaVerifier.checkExpression(expression));
        }
    }

    static String mysqlQualifiedView() {
        return "select `information_schema`.`t`.`TRIGGER_NAME` AS `TRIGGER_NAME`,`information_schema`.`t`.`EVENT_OBJECT_TABLE` AS `EVENT_OBJECT_TABLE`,`information_schema`.`t`.`ACTION_TIMING` AS `ACTION_TIMING`,`information_schema`.`t`.`EVENT_MANIPULATION` AS `EVENT_MANIPULATION`,`information_schema`.`t`.`ACTION_STATEMENT` AS `ACTION_STATEMENT` from `information_schema`.`TRIGGERS` `t` where ((`information_schema`.`t`.`TRIGGER_SCHEMA` = database()) and (`information_schema`.`t`.`EVENT_OBJECT_TABLE` in ('team_members','team_membership_audits')))";
    }

    @Test
    void actualMysqlQualifiedViewMatchesPinnedProjectionAndScopeThroughFullVerifier() {
        var sources = MembershipMigrationManifest.load(approved());
        var data = metadataFixture(sources);
        String expected = (String) data.get("view").getFirst().get("VIEW_DEFINITION");
        assertEquals(
                MembershipSchemaVerifier.viewDefinition(expected),
                MembershipSchemaVerifier.viewDefinition(mysqlQualifiedView()));
        var row = new HashMap<String, Object>(data.get("view").getFirst());
        row.put("VIEW_DEFINITION", mysqlQualifiedView());
        data.put("view", List.of(row));
        assertDoesNotThrow(
                () -> MembershipSchemaVerifier.verify(sql -> metadataQuery(sql, data), sources));
    }

    @Test
    void qualifiedViewStillRejectsWrongDatabaseTablesSourceProjectionOrBroadenedScope() {
        var sources = MembershipMigrationManifest.load(approved());
        var data = metadataFixture(sources);
        var row = new HashMap<String, Object>(data.get("view").getFirst());
        data.put("view", List.of(row));
        String actual = mysqlQualifiedView();
        for (String changed :
                List.of(
                        actual.replace("'team_members'", "'team'"),
                        actual.replace("'team_membership_audits'", "'team_membership'"),
                        actual.replace("database()", "'another_schema'"),
                        actual.replace("team_membership_audits", "users"),
                        actual.replace(
                                "in ('team_members','team_membership_audits')",
                                "in ('team_members','team_membership_audits','users')"),
                        actual.replace(" where ", " where 1=1 or "),
                        actual.replace("information_schema", "other_schema"),
                        actual.replace("ACTION_STATEMENT", "TRIGGER_SCHEMA"))) {
            row.put("VIEW_DEFINITION", changed);
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            MembershipSchemaVerifier.verify(
                                    sql -> metadataQuery(sql, data), sources));
        }
    }

    @Test
    void qualifiedIdentifierNormalizationNeverRewritesStringLiterals() {
        String literal = "information_schema.t.TRIGGER_SCHEMA";
        String actual = mysqlQualifiedView().replace("database()", "'" + literal + "'");
        String normalized = MembershipSchemaVerifier.viewDefinition(actual);
        assertTrue(normalized.contains("'" + literal + "'"));
        assertNotEquals(MembershipSchemaVerifier.viewDefinition(mysqlQualifiedView()), normalized);
    }

    @Test
    void actualFlyway9223ManifestValidationUsesDefaultLoggerAndLeavesHistoryUntouched()
            throws Exception {
        assertEquals("9.22.3", org.flywaydb.core.internal.license.VersionPrinter.getVersion());
        var ds = new org.h2.jdbcx.JdbcDataSource();
        ds.setURL("jdbc:h2:mem:manifest_logger_" + UUID.randomUUID());
        var sources = MembershipMigrationManifest.load(approved());
        try (var keepAlive = ds.getConnection()) {
            createManifestHistory(keepAlive, sources);
            assertDoesNotThrow(() -> MembershipMigrationManifest.validate(ds, sources));
            try (var query = keepAlive.createStatement();
                    var rows =
                            query.executeQuery("SELECT COUNT(*) FROM \"flyway_schema_history\"")) {
                assertTrue(rows.next());
                assertEquals(5, rows.getInt(1));
            }
        }
    }

    @Test
    void actualManifestValidationStillRejectsChecksumDriftWithoutRepairingHistory()
            throws Exception {
        var ds = new org.h2.jdbcx.JdbcDataSource();
        ds.setURL("jdbc:h2:mem:manifest_checksum_" + UUID.randomUUID());
        var sources = MembershipMigrationManifest.load(approved());
        try (var keepAlive = ds.getConnection()) {
            createManifestHistory(keepAlive, sources);
            assertNotEquals(
                    0,
                    MembershipMigrationManifest.checksum(
                            MembershipMigrationManifest.SCRIPT,
                            sources.get(MembershipMigrationManifest.SCRIPT)));
            try (var sql = keepAlive.createStatement()) {
                sql.executeUpdate(
                        "UPDATE \"flyway_schema_history\" SET \"checksum\"=0 WHERE \"version\"='5'");
            }
            assertThrows(
                    org.flywaydb.core.api.exception.FlywayValidateException.class,
                    () -> MembershipMigrationManifest.validate(ds, sources));
            try (var query = keepAlive.createStatement();
                    var rows =
                            query.executeQuery(
                                    "SELECT \"checksum\" FROM \"flyway_schema_history\" WHERE \"version\"='5'")) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1));
            }
        }
    }

    static void createManifestHistory(
            java.sql.Connection connection, SortedMap<String, String> sources)
            throws java.sql.SQLException {
        try (var sql = connection.createStatement()) {
            sql.execute(
                    "CREATE TABLE \"flyway_schema_history\" (\"installed_rank\" INT NOT NULL PRIMARY KEY,\"version\" VARCHAR(50),\"description\" VARCHAR(200) NOT NULL,\"type\" VARCHAR(20) NOT NULL,\"script\" VARCHAR(1000) NOT NULL,\"checksum\" INT,\"installed_by\" VARCHAR(100) NOT NULL,\"installed_on\" TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,\"execution_time\" INT NOT NULL,\"success\" BOOLEAN NOT NULL)");
        }
        try (var insert =
                connection.prepareStatement(
                        "INSERT INTO \"flyway_schema_history\" (\"installed_rank\",\"version\",\"description\",\"type\",\"script\",\"checksum\",\"installed_by\",\"execution_time\",\"success\") VALUES (?,?,?,'SQL',?,?,'fixture',0,TRUE)")) {
            int version = 0;
            for (var source : sources.entrySet()) {
                insert.setInt(1, ++version);
                insert.setString(2, Integer.toString(version));
                insert.setString(
                        3,
                        source.getKey()
                                .substring(
                                        source.getKey().indexOf("__") + 2,
                                        source.getKey().length() - 4)
                                .replace('_', ' '));
                insert.setString(4, source.getKey());
                insert.setInt(
                        5,
                        MembershipMigrationManifest.checksum(source.getKey(), source.getValue()));
                insert.executeUpdate();
            }
        }
    }
}
