package com.sporthub.config;

import jakarta.persistence.EntityManager;
import java.util.*;
import java.util.function.Function;
import javax.sql.DataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import static com.sporthub.config.WorkflowSchemaModel.require;

public final class WorkflowSchemaVerifier {
    private WorkflowSchemaVerifier() {}

    public static void unit(
            EntityManager em, PlatformTransactionManager manager, DataSource datasource) {
        require(em != null && datasource != null && manager instanceof JpaTransactionManager);
        var tx = (JpaTransactionManager) manager;
        require(
                tx.getEntityManagerFactory() == em.getEntityManagerFactory()
                        && tx.getDataSource() == datasource
                        && "UTC"
                                .equals(
                                        String.valueOf(
                                                em.getEntityManagerFactory()
                                                        .getProperties()
                                                        .get("hibernate.jdbc.time_zone"))));
        for (var type : SeasonRegistrationCandidate.additionalTypes())
            em.getMetamodel().entity(type);
    }

    public static void verify(
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> sourceBytes,
            String schema,
            String runtimeUser) {
        require(
                schema != null
                        && (DevelopmentV13Bootstrap.validSchema(schema))
                        && runtimeUser != null
                        && !runtimeUser.isBlank());
        var sources = SeasonRegistrationCandidate.inventory(sourceBytes);
        var identity =
                query.apply(
                        "SELECT DATABASE() AS db,@@foreign_key_checks AS fk,@@unique_checks AS uk,@@sql_mode AS mode,@@session.time_zone AS tz");
        require(
                identity.size() == 1
                        && schema.equals(text(identity.getFirst(), "db"))
                        && number(identity.getFirst(), "fk") == 1
                        && number(identity.getFirst(), "uk") == 1
                        && Set.of("+00:00", "UTC").contains(text(identity.getFirst(), "tz"))
                        && text(identity.getFirst(), "mode").contains("NO_ENGINE_SUBSTITUTION")
                        && (text(identity.getFirst(), "mode").contains("STRICT_TRANS_TABLES")
                                || text(identity.getFirst(), "mode")
                                        .contains("STRICT_ALL_TABLES")));
        var history =
                query.apply(
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank");
        var facts =
                history.stream()
                        .map(
                                r ->
                                        new SeasonRegistrationCandidate.Applied(
                                                Math.toIntExact(number(r, "installed_rank")),
                                                text(r, "version"),
                                                text(r, "script"),
                                                Math.toIntExact(number(r, "checksum")),
                                                number(r, "success") == 1,
                                                text(r, "type")))
                        .toList();
        require(SeasonRegistrationCandidate.history(sourceBytes, facts) == 9);

        var base = new TreeMap<>(sources);
        base.remove(SeasonRegistrationCandidate.V8);
        base.remove(SeasonRegistrationCandidate.V9);
        Function<String, List<Map<String, Object>>> prefix =
                sql ->
                        sql.equals(
                                        "SELECT version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank")
                                ? history.subList(0, 7)
                                : query.apply(sql);
        verifyBase(prefix, base, schema, runtimeUser);
        verifyObjects(query, sources, schema);
    }

    static void verifyBase(
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> base,
            String schema,
            String runtimeUser) {

        MembershipSchemaVerifier.verifyWorkflowPrefix(query, base, schema, runtimeUser);
    }

    static void verifyBase(
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> base,
            String schema,
            String runtimeUser,
            String approvedDefiner) {
        MembershipSchemaVerifier.verifyWorkflowPrefix(
                query, base, schema, runtimeUser, approvedDefiner);
    }

    static void verifyBase(
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> base,
            String schema,
            String runtimeUser,
            String approvedDefiner,
            boolean installedRuntime) {
        MembershipSchemaVerifier.verifyWorkflowPrefix(
                query, base, schema, runtimeUser, approvedDefiner, installedRuntime);
    }

    static void verifyObjects(
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> sources,
            String schema) {
        verifyModel(query, new WorkflowSchemaModel(sources), schema);
    }

    static void verifyModel(
            Function<String, List<Map<String, Object>>> query,
            WorkflowSchemaModel model,
            String schema) {
        String scope =
                "("
                        + String.join(
                                ",",
                                model.tables.keySet().stream().map(t -> "'" + t + "'").toList())
                        + ")";
        var tables =
                query.apply(
                        "SELECT TABLE_NAME,TABLE_TYPE,ENGINE,TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN "
                                + scope);
        var columns =
                query.apply(
                        "SELECT TABLE_NAME,COLUMN_NAME,ORDINAL_POSITION,COLUMN_TYPE,IS_NULLABLE,EXTRA,COLUMN_DEFAULT,COLLATION_NAME,DATETIME_PRECISION,GENERATION_EXPRESSION FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN "
                                + scope
                                + " ORDER BY TABLE_NAME,ORDINAL_POSITION");
        var indexes =
                query.apply(
                        "SELECT TABLE_NAME,INDEX_NAME,COLUMN_NAME,SEQ_IN_INDEX,NON_UNIQUE,SUB_PART,EXPRESSION,INDEX_TYPE,IS_VISIBLE FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN "
                                + scope
                                + " ORDER BY TABLE_NAME,INDEX_NAME,SEQ_IN_INDEX");
        var fks =
                query.apply(
                        "SELECT k.TABLE_NAME,k.CONSTRAINT_NAME,k.COLUMN_NAME,k.ORDINAL_POSITION,k.REFERENCED_TABLE_SCHEMA,k.REFERENCED_TABLE_NAME,k.REFERENCED_COLUMN_NAME,r.UPDATE_RULE,r.DELETE_RULE FROM information_schema.KEY_COLUMN_USAGE k JOIN information_schema.REFERENTIAL_CONSTRAINTS r ON r.CONSTRAINT_SCHEMA=k.CONSTRAINT_SCHEMA AND r.TABLE_NAME=k.TABLE_NAME AND r.CONSTRAINT_NAME=k.CONSTRAINT_NAME WHERE k.TABLE_SCHEMA=DATABASE() AND k.REFERENCED_TABLE_NAME IS NOT NULL AND k.TABLE_NAME IN "
                                + scope
                                + " ORDER BY k.TABLE_NAME,k.CONSTRAINT_NAME,k.ORDINAL_POSITION");
        var checks =
                query.apply(
                        "SELECT t.TABLE_NAME,t.CONSTRAINT_NAME,t.ENFORCED,c.CHECK_CLAUSE FROM information_schema.TABLE_CONSTRAINTS t JOIN information_schema.CHECK_CONSTRAINTS c ON c.CONSTRAINT_SCHEMA=t.CONSTRAINT_SCHEMA AND c.CONSTRAINT_NAME=t.CONSTRAINT_NAME WHERE t.CONSTRAINT_SCHEMA=DATABASE() AND t.TABLE_NAME IN "
                                + scope
                                + " AND t.CONSTRAINT_TYPE='CHECK'");
        for (var entry : model.tables.entrySet()) {
            String table = entry.getKey();
            var shape = entry.getValue();
            var storage = single(tables, "TABLE_NAME", table);
            require(
                    "BASE TABLE".equals(text(storage, "TABLE_TYPE"))
                            && "InnoDB".equals(text(storage, "ENGINE"))
                            && "utf8mb4_0900_ai_ci".equals(text(storage, "TABLE_COLLATION")));
            if (shape.exact) require(selected(columns, table).size() == shape.columns.size());
            int ordinal = 0;
            for (var expected : shape.columns.entrySet()) {
                ordinal++;
                var row = single(columns, "TABLE_NAME", table, "COLUMN_NAME", expected.getKey());
                var c = expected.getValue();
                String actual = text(row, "COLUMN_TYPE").toLowerCase(Locale.ROOT);
                require(
                        (c.type().equals("boolean")
                                        ? Set.of("tinyint", "tinyint(1)").contains(actual)
                                        : actual.equals(c.type()))
                                && (c.nullable() ? "YES" : "NO").equals(text(row, "IS_NULLABLE"))
                                && c.extra().equals(text(row, "EXTRA"))
                                && Objects.equals(c.collation(), value(row, "COLLATION_NAME"))
                                && Objects.equals(
                                        c.defaultValue(),
                                        value(row, "COLUMN_DEFAULT") == null
                                                ? null
                                                : text(row, "COLUMN_DEFAULT")));
                if (shape.exact) require(number(row, "ORDINAL_POSITION") == ordinal);
                if (c.type().equals("datetime(6)")) require(number(row, "DATETIME_PRECISION") == 6);
                require(
                        c.generated().isEmpty()
                                ? text(row, "GENERATION_EXPRESSION").isEmpty()
                                : WorkflowSqlExpression.normalize(c.generated())
                                        .equals(
                                                WorkflowSqlExpression.normalize(
                                                        text(row, "GENERATION_EXPRESSION"))));
            }
            var actualKeys = selected(indexes, table);
            if (shape.exact)
                require(
                        actualKeys.stream().map(r -> text(r, "INDEX_NAME")).distinct().count()
                                == shape.keys.size());
            for (var expected : shape.keys.entrySet()) {
                var rows =
                        actualKeys.stream()
                                .filter(r -> expected.getKey().equals(text(r, "INDEX_NAME")))
                                .toList();
                require(
                        rows.stream()
                                .map(r -> text(r, "COLUMN_NAME"))
                                .toList()
                                .equals(expected.getValue().columns()));
                for (int i = 0; i < rows.size(); i++) {
                    var r = rows.get(i);
                    require(
                            number(r, "SEQ_IN_INDEX") == i + 1
                                    && number(r, "NON_UNIQUE")
                                            == (expected.getValue().unique() ? 0 : 1)
                                    && value(r, "SUB_PART") == null
                                    && value(r, "EXPRESSION") == null
                                    && "BTREE".equals(text(r, "INDEX_TYPE"))
                                    && "YES".equals(text(r, "IS_VISIBLE")));
                }
            }
            var actualFks = selected(fks, table);
            if (shape.exact)
                require(
                        actualFks.stream().map(r -> text(r, "CONSTRAINT_NAME")).distinct().count()
                                == shape.fks.size());
            for (var expected : shape.fks.entrySet()) {
                var rows =
                        actualFks.stream()
                                .filter(r -> expected.getKey().equals(text(r, "CONSTRAINT_NAME")))
                                .toList();
                var fk = expected.getValue();
                require(
                        rows.stream().map(r -> text(r, "COLUMN_NAME")).toList().equals(fk.columns())
                                && rows.stream()
                                        .map(r -> text(r, "REFERENCED_COLUMN_NAME"))
                                        .toList()
                                        .equals(fk.parentColumns()));
                for (int i = 0; i < rows.size(); i++) {
                    var r = rows.get(i);
                    require(
                            number(r, "ORDINAL_POSITION") == i + 1
                                    && schema.equals(text(r, "REFERENCED_TABLE_SCHEMA"))
                                    && fk.parent().equals(text(r, "REFERENCED_TABLE_NAME"))
                                    && "RESTRICT".equals(text(r, "UPDATE_RULE"))
                                    && "RESTRICT".equals(text(r, "DELETE_RULE")));
                }
            }
            var actualChecks = selected(checks, table);
            if (shape.exact) require(actualChecks.size() == shape.checks.size());
            for (var expected : shape.checks.entrySet()) {
                var row = single(checks, "TABLE_NAME", table, "CONSTRAINT_NAME", expected.getKey());
                require(
                        "YES".equals(text(row, "ENFORCED"))
                                && WorkflowSqlExpression.normalize(expected.getValue())
                                        .equals(
                                                WorkflowSqlExpression.normalize(
                                                        text(row, "CHECK_CLAUSE"))));
            }
        }
        var triggers =
                query.apply(
                        "SELECT TRIGGER_NAME,EVENT_OBJECT_TABLE,ACTION_TIMING,EVENT_MANIPULATION,ACTION_STATEMENT,ACTION_ORDER FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE() AND EVENT_OBJECT_TABLE IN "
                                + scope);
        require(triggers.size() == model.triggers.size());
        for (var expected : model.triggers) {
            var row = single(triggers, "TRIGGER_NAME", expected.name());
            require(
                    expected.table().equals(text(row, "EVENT_OBJECT_TABLE"))
                            && "BEFORE".equals(text(row, "ACTION_TIMING"))
                            && expected.event().equals(text(row, "EVENT_MANIPULATION"))
                            && number(row, "ACTION_ORDER") == expected.order()
                            && MembershipSchemaVerifier.canonical(expected.body())
                                    .equals(
                                            MembershipSchemaVerifier.canonical(
                                                    text(row, "ACTION_STATEMENT"))));
        }
    }

    static List<Map<String, Object>> selected(List<Map<String, Object>> rows, String table) {
        return rows.stream().filter(r -> table.equals(text(r, "TABLE_NAME"))).toList();
    }

    static Map<String, Object> single(List<Map<String, Object>> rows, String... pairs) {
        var matches =
                rows.stream()
                        .filter(
                                r -> {
                                    for (int i = 0; i < pairs.length; i += 2)
                                        if (!pairs[i + 1].equals(text(r, pairs[i]))) return false;
                                    return true;
                                })
                        .toList();
        require(matches.size() == 1);
        return matches.getFirst();
    }

    static Object value(Map<String, Object> row, String key) {
        for (var e : row.entrySet()) if (e.getKey().equalsIgnoreCase(key)) return e.getValue();
        return null;
    }

    static String text(Map<String, Object> row, String key) {
        Object v = value(row, key);
        return v == null ? "" : v.toString();
    }

    static long number(Map<String, Object> row, String key) {
        Object v = value(row, key);
        return Boolean.TRUE.equals(v) ? 1 : v instanceof Number n ? n.longValue() : Long.MIN_VALUE;
    }
}
