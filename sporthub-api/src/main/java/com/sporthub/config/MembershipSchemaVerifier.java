package com.sporthub.config;

import java.util.*;
import java.util.regex.*;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;

public final class MembershipSchemaVerifier {
    private static final String TABLES = "('team_members','team_membership_audits')";

    private MembershipSchemaVerifier() {}

    public static void verify(DataSource ds, SortedMap<String, String> sources) {
        verify(ds, sources, LocalDevelopmentTargetGuard.SCHEMA);
    }

    public static void verify(DataSource ds, SortedMap<String, String> sources, String schema) {
        verify(new JdbcTemplate(ds)::queryForList, sources, schema);
    }

    static void verify(
            Function<String, List<Map<String, Object>>> query, SortedMap<String, String> sources) {
        verify(query, sources, LocalDevelopmentTargetGuard.SCHEMA);
    }

    static void verify(
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> sources,
            String schema) {
        verify(query, sources, schema, null);
    }

    public static void verifyDevelopment(
            org.springframework.core.env.Environment env,
            DataSource ds,
            SortedMap<String, String> sources) {
        PortableDevelopmentGuard.connection(env, ds, false);
        verifyDevelopment(env, new JdbcTemplate(ds)::queryForList, sources);
    }

    static void verifyDevelopment(
            org.springframework.core.env.Environment env,
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> sources) {
        String schema = PortableDevelopmentGuard.configured(env).schema();
        verify(query, sources, schema, env.getProperty("spring.datasource.username"));
    }

    static void verifyWorkflowPrefix(
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> sources,
            String schema,
            String runtimeUser) {
        verify(query, sources, schema, runtimeUser);
    }

    static void verifyWorkflowPrefix(
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> sources,
            String schema,
            String runtimeUser,
            String approvedDefiner) {
        verify(query, sources, schema, runtimeUser, approvedDefiner);
    }

    private static void verify(
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> sources,
            String schema,
            String developmentUser) {
        verify(query, sources, schema, developmentUser, null);
    }

    static void verifyWorkflowPrefix(
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> sources,
            String schema,
            String user,
            String definer,
            boolean installedRuntime) {
        verify(query, sources, schema, user, definer, installedRuntime);
    }

    private static void verify(
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> sources,
            String schema,
            String developmentUser,
            String approvedDefiner) {
        verify(query, sources, schema, developmentUser, approvedDefiner, false);
    }

    private static void verify(
            Function<String, List<Map<String, Object>>> query,
            SortedMap<String, String> sources,
            String schema,
            String developmentUser,
            String approvedDefiner,
            boolean installedRuntime) {
        require(
                schema != null && DevelopmentV13Bootstrap.validSchema(schema),
                "Invalid schema scope");
        var history =
                query.apply(
                        "SELECT version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank");
        require(
                (sources.size() == 5 || sources.size() == 6 || sources.size() == 7)
                        && history.size() == sources.size(),
                "Exact approved migration history required");
        if (sources.size() >= 6) RuntimeMigrationManifest.requireSources(sources);
        int version = 0;
        for (var source : sources.entrySet()) {
            var row = history.get(version++);
            require(
                    Integer.toString(version).equals(text(row, "version"))
                            && source.getKey().equals(text(row, "script"))
                            && number(row, "checksum")
                                    == MembershipMigrationManifest.checksum(
                                            source.getKey(), source.getValue())
                            && (Boolean.TRUE.equals(value(row, "success"))
                                    || number(row, "success") == 1)
                            && "SQL".equals(text(row, "type")),
                    "Migration history rejected");
        }
        var identity = query.apply("SELECT CURRENT_USER() AS principal,CURRENT_ROLE() AS roles");
        require(
                identity.size() == 1
                        && (developmentUser == null
                                ? !text(identity.getFirst(), "principal")
                                        .toLowerCase(Locale.ROOT)
                                        .startsWith("root@")
                                : text(identity.getFirst(), "principal")
                                        .startsWith(developmentUser + "@"))
                        && "NONE".equals(text(identity.getFirst(), "roles")),
                "Restricted runtime identity required");

        boolean developerDml = schema.matches("sporthub_dev_[a-z0-9][a-z0-9_]{0,40}");
        if (installedRuntime) {
            CloudRuntime.requireGrants(query.apply("SHOW GRANTS FOR CURRENT_USER"), schema);
        } else if (developmentUser != null) {
            var grants =
                    query.apply("SHOW GRANTS FOR CURRENT_USER").stream()
                            .map(row -> String.valueOf(row.values().iterator().next()))
                            .toList();
            PortableDevelopmentGuard.developmentPrivileges(
                    grants, schema, "root".equals(developmentUser), false);
        } else {
            var coverage = new HashMap<String, Set<String>>();
            var required =
                    Map.of(
                            "sports",
                            Set.of("SELECT", "UPDATE"),
                            "users",
                            Set.of("SELECT", "UPDATE"),
                            "teams",
                            Set.of("SELECT", "UPDATE"),
                            "team_members",
                            Set.of("SELECT", "INSERT", "UPDATE"),
                            "team_membership_audits",
                            Set.of("SELECT", "INSERT"),
                            "team_membership_schema_triggers",
                            Set.of("SELECT", "SHOW VIEW"));
            for (var grant : query.apply("SHOW GRANTS FOR CURRENT_USER")) {
                String sql = String.valueOf(grant.values().iterator().next());
                if (sql.startsWith("GRANT USAGE ON *.* TO ") && !sql.contains("WITH GRANT OPTION"))
                    continue;
                var match = Pattern.compile("^GRANT (.+) ON (.+) TO .+$").matcher(sql);
                require(
                        match.matches() && !sql.contains("WITH GRANT OPTION"),
                        "Unscoped runtime grant");
                var privileges = new HashSet<>(Arrays.asList(match.group(1).split(",\\s*")));
                require(
                        Set.of("SELECT", "INSERT", "UPDATE", "DELETE", "SHOW VIEW")
                                .containsAll(privileges),
                        "Unsafe runtime privilege");
                String target = match.group(2).replace(String.valueOf((char) 96), "");
                int dot = target.indexOf('.');
                require(dot > 0, "Invalid grant scope");
                String database = target.substring(0, dot), table = target.substring(dot + 1);
                String escaped = schema.replace("_", String.valueOf((char) 92) + "_");
                require(
                        database.equals(table.equals("*") ? escaped : schema),
                        "Grant outside exact schema");
                if (!developerDml && privileges.contains("DELETE"))
                    require(
                            Set.of("role_permissions", "user_roles").contains(table),
                            "Runtime DELETE outside permission-assignment scope");
                require(
                        developerDml
                                || !(table.equals("*") || table.equals("team_membership_audits"))
                                || !privileges.contains("UPDATE"),
                        "Runtime audit UPDATE forbidden");
                for (String name : required.keySet())
                    if (table.equals("*") || table.equals(name))
                        coverage.computeIfAbsent(name, k -> new HashSet<>()).addAll(privileges);
            }
            for (var entry : required.entrySet())
                require(
                        coverage.getOrDefault(entry.getKey(), Set.of())
                                .containsAll(entry.getValue()),
                        "Required runtime grants absent");
        }
        String sql = sources.get(MembershipMigrationManifest.SCRIPT);
        require(sql != null, "Membership source absent");
        var blocks = new LinkedHashMap<String, String>();
        var create =
                Pattern.compile(
                                "(?is)CREATE TABLE (team_members|team_membership_audits) \\((.*?)\\) ENGINE=InnoDB")
                        .matcher(sql);
        while (create.find()) blocks.put(create.group(1), create.group(2));
        var alter =
                Pattern.compile("(?is)ALTER TABLE team_members(.*?);", Pattern.DOTALL).matcher(sql);
        require(alter.find() && blocks.size() == 2, "Expected tables absent in source");
        blocks.merge("team_members", alter.group(1), String::concat);
        var actualTables =
                query.apply(
                        "SELECT TABLE_NAME,ENGINE,TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN "
                                + TABLES);
        require(actualTables.size() == 2, "Membership tables missing");
        for (var t : actualTables)
            require(
                    "InnoDB".equals(text(t, "ENGINE"))
                            && "utf8mb4_0900_ai_ci".equals(text(t, "TABLE_COLLATION")),
                    "Table storage mismatch");
        var columns =
                query.apply(
                        "SELECT TABLE_NAME,COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE,DATETIME_PRECISION,EXTRA,COLLATION_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN "
                                + TABLES);
        var unique =
                query.apply(
                        "SELECT TABLE_NAME,INDEX_NAME,COLUMN_NAME,SEQ_IN_INDEX FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN "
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
            int count = 0;
            var cols =
                    Pattern.compile(
                                    "(?im)^\\s*(?:ADD COLUMN )?(\\w+) (BIGINT|VARCHAR\\(\\d+\\)|DATETIME\\(6\\)) (.*)")
                            .matcher(body);
            while (cols.find()) {
                count++;
                String name = cols.group(1), type = cols.group(2), nullable = cols.group(3);
                var row = single(columns, "TABLE_NAME", table, "COLUMN_NAME", name);
                require(
                        type.equalsIgnoreCase(text(row, "COLUMN_TYPE"))
                                && (nullable.contains("NOT NULL") ? "NO" : "YES")
                                        .equals(text(row, "IS_NULLABLE")),
                        "Column mismatch");
                if (name.equals("command_id") || name.equals("command_fingerprint"))
                    require(
                            "ascii_bin".equals(text(row, "COLLATION_NAME")),
                            "Command collation mismatch");
                if (type.startsWith("DATETIME"))
                    require(number(row, "DATETIME_PRECISION") == 6, "Timestamp precision mismatch");
                if (name.equals("id"))
                    require(
                            text(row, "EXTRA").contains("auto_increment"),
                            "Generated identity missing");
            }
            require(
                    columns.stream().filter(c -> table.equals(text(c, "TABLE_NAME"))).count()
                            == count,
                    "Unexpected membership columns");
            var keys =
                    Pattern.compile("(?is)(?:CONSTRAINT (\\w+) UNIQUE|PRIMARY KEY) \\(([^)]+)\\)")
                            .matcher(body);
            while (keys.find()) {
                String key = keys.group(1) == null ? "PRIMARY" : keys.group(1);
                var names =
                        unique.stream()
                                .filter(
                                        r ->
                                                table.equals(text(r, "TABLE_NAME"))
                                                        && key.equals(text(r, "INDEX_NAME")))
                                .map(r -> text(r, "COLUMN_NAME"))
                                .toList();
                require(names.equals(names(keys.group(2))), "Unique key mismatch");
            }
            var fk =
                    Pattern.compile(
                                    "(?is)CONSTRAINT (\\w+) FOREIGN KEY \\(([^)]+)\\)\\s*REFERENCES (\\w+)\\(([^)]+)\\)\\s*ON UPDATE RESTRICT ON DELETE RESTRICT")
                            .matcher(body);
            while (fk.find()) {
                String name = fk.group(1), parent = fk.group(3);
                var rows =
                        fks.stream()
                                .filter(
                                        r ->
                                                table.equals(text(r, "TABLE_NAME"))
                                                        && name.equals(text(r, "CONSTRAINT_NAME")))
                                .toList();
                require(
                        rows.stream()
                                        .map(r -> text(r, "COLUMN_NAME"))
                                        .toList()
                                        .equals(names(fk.group(2)))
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
                        "Foreign key mismatch");
            }
            var ck = Pattern.compile("(?is)CONSTRAINT (\\w+) CHECK\\s*\\(").matcher(body);
            int checkCount = 0;
            while (ck.find()) {
                checkCount++;
                var row = single(checks, "TABLE_NAME", table, "CONSTRAINT_NAME", ck.group(1));
                require(
                        "YES".equals(text(row, "ENFORCED"))
                                && checkExpression(expression(body, ck.end() - 1))
                                        .equals(checkExpression(text(row, "CHECK_CLAUSE"))),
                        "CHECK definition mismatch");
            }
            require(
                    checks.stream().filter(r -> table.equals(text(r, "TABLE_NAME"))).count()
                            == checkCount,
                    "Unexpected CHECK constraints");
        }
        var viewRows =
                query.apply(
                        "SELECT VIEW_DEFINITION,SECURITY_TYPE,DEFINER FROM information_schema.VIEWS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='team_membership_schema_triggers'");
        require(
                viewRows.size() == 1
                        && "DEFINER".equals(text(viewRows.getFirst(), "SECURITY_TYPE"))
                        && (approvedDefiner != null
                                ? approvedDevelopmentViewDefiner(
                                        text(viewRows.getFirst(), "DEFINER"),
                                        approvedDefiner,
                                        developmentUser,
                                        text(identity.getFirst(), "principal"))
                                : developmentUser != null
                                        ? text(identity.getFirst(), "principal")
                                                .equals(text(viewRows.getFirst(), "DEFINER"))
                                        : !text(viewRows.getFirst(), "DEFINER")
                                                        .toLowerCase(Locale.ROOT)
                                                        .startsWith("root@")
                                                && !text(identity.getFirst(), "principal")
                                                        .equals(
                                                                text(
                                                                        viewRows.getFirst(),
                                                                        "DEFINER"))),
                "Restricted metadata-view definer required");
        int viewStart =
                sql.indexOf("CREATE SQL SECURITY DEFINER VIEW team_membership_schema_triggers AS");
        require(viewStart >= 0, "Metadata view source absent");
        String expectedView =
                sql.substring(sql.indexOf("SELECT ", viewStart), sql.indexOf(';', viewStart));
        require(
                viewDefinition(expectedView)
                        .equals(viewDefinition(text(viewRows.getFirst(), "VIEW_DEFINITION"))),
                "Metadata view scope mismatch");
        var triggers =
                query.apply(
                        "SELECT TRIGGER_NAME,EVENT_OBJECT_TABLE,ACTION_TIMING,EVENT_MANIPULATION,ACTION_STATEMENT FROM team_membership_schema_triggers");
        var pattern =
                Pattern.compile(
                                "(?is)CREATE TRIGGER (\\w+) BEFORE (INSERT|UPDATE|DELETE) ON (\\w+) FOR EACH ROW\\s*(.*?)\\$\\$")
                        .matcher(sql);
        int count = 0;
        while (pattern.find()) {
            count++;
            var row = single(triggers, "TRIGGER_NAME", pattern.group(1));
            require(
                    pattern.group(3).equals(text(row, "EVENT_OBJECT_TABLE"))
                            && "BEFORE".equals(text(row, "ACTION_TIMING"))
                            && pattern.group(2).equals(text(row, "EVENT_MANIPULATION"))
                            && canonical(pattern.group(4))
                                    .equals(canonical(text(row, "ACTION_STATEMENT"))),
                    "Audit/membership trigger mismatch");
        }
        require(count == 5 && triggers.size() == 5, "Exact membership triggers required");
        if (sources.size() >= 6) TournamentSchemaVerifier.verify(query, sources, schema);
    }

    static boolean approvedViewDefiner(String actual, String approved) {
        return approved != null
                && approved.matches("[A-Za-z0-9_.$-]+@[%A-Za-z0-9_.:-]+")
                && !approved.toLowerCase(Locale.ROOT).startsWith("root@")
                && approved.equals(actual);
    }

    static boolean approvedDevelopmentViewDefiner(
            String actual, String approved, String developmentUser, String principal) {
        return approvedViewDefiner(actual, approved)
                || ("root".equals(developmentUser)
                        && "root@localhost".equals(principal)
                        && principal.equals(approved)
                        && approved.equals(actual));
    }

    private static List<String> names(String names) {
        return Arrays.stream(names.split(",")).map(String::strip).toList();
    }

    private static String expression(String sql, int start) {
        int depth = 0;
        boolean quoted = false;
        for (int i = start; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (c == '\'') quoted = !quoted;
            if (!quoted) {
                if (c == '(') depth++;
                if (c == ')' && --depth == 0) return sql.substring(start + 1, i);
            }
        }
        throw new IllegalStateException("Malformed constraint source");
    }

    static String canonical(String text) {
        text =
                text.replaceAll("(?i)_[a-z0-9]+(?=')", "")
                        .replace(String.valueOf((char) 96), "")
                        .replaceAll(
                                "(?i)cast\\((\\w+)\\s+as\\s+char\\s+charset\\s+binary\\)",
                                "binary $1");
        text = text.replaceAll("(?m)--[^\\r\\n]*", "");
        var out = new StringBuilder();
        boolean quoted = false;
        for (char c : text.toCharArray()) {
            if (c == '\'') quoted = !quoted;
            if (quoted || c == '\'') out.append(c);
            else if (!Character.isWhitespace(c)) out.append(Character.toLowerCase(c));
        }
        return out.toString();
    }

    private static String metadataSyntax(String sql) {
        var syntax =
                Pattern.compile(
                                "'(?:''|[^'])*'|(?i)_[a-z0-9]+\\\\'([^'\\\\]*)\\\\'|_[a-z0-9]+(?=')|"
                                        + (char) 96
                                        + "[a-zA-Z0-9_]+"
                                        + (char) 96)
                        .matcher(sql);
        String clean =
                syntax.replaceAll(
                        m -> {
                            String token = m.group();
                            if (m.group(1) != null)
                                return Matcher.quoteReplacement("'" + m.group(1) + "'");
                            if (token.startsWith("_")) return "";
                            if (token.startsWith(String.valueOf((char) 96)))
                                return Matcher.quoteReplacement(
                                        token.substring(1, token.length() - 1));
                            return Matcher.quoteReplacement(token);
                        });
        var casts =
                Pattern.compile(
                                "'(?:''|[^'])*'|(?i)cast\\((\\w+)\\s+as\\s+char\\s+charset\\s+binary\\)")
                        .matcher(clean);
        return casts.replaceAll(
                m ->
                        Matcher.quoteReplacement(
                                m.group(1) == null ? m.group() : "BINARY " + m.group(1)));
    }

    static String viewDefinition(String sql) {
        String clean = metadataSyntax(sql);

        var identifiers =
                Pattern.compile(
                                "'(?:''|[^'])*'|(?i)(?<![\\w.])information_schema\\.t\\.(TRIGGER_NAME|EVENT_OBJECT_TABLE|ACTION_TIMING|EVENT_MANIPULATION|ACTION_STATEMENT|TRIGGER_SCHEMA)(?![\\w.])")
                        .matcher(clean);
        clean =
                identifiers.replaceAll(
                        m ->
                                Matcher.quoteReplacement(
                                        m.group(1) == null ? m.group() : "t." + m.group(1)));
        var match =
                Pattern.compile(
                                "(?is)^(SELECT .*?\\s+FROM information_schema\\.TRIGGERS (?:AS )?t)\\s+WHERE (.*)$")
                        .matcher(clean.strip());
        require(match.matches(), "Unexpected metadata view source");
        return canonical(match.group(1).replaceAll("\\s+", " ").replaceAll("(?i) AS t$", " t"))
                + " WHERE "
                + checkExpression(match.group(2));
    }

    static String checkExpression(String sql) {
        return new CheckExpression(sql).parse();
    }

    private static final class CheckExpression {
        private final List<String> tokens = new ArrayList<>();
        private int index;

        CheckExpression(String sql) {
            sql = metadataSyntax(sql);
            var token =
                    Pattern.compile(
                                    "\\s+|'(?:''|[^'])*'|[a-zA-Z_][a-zA-Z_0-9.]*|[0-9]+|<>|>=|<=|[(),=<>+*/-]")
                            .matcher(sql);
            int end = 0;
            while (token.find()) {
                require(token.start() == end, "Unsupported CHECK token");
                end = token.end();
                String value = token.group();
                if (!value.isBlank())
                    tokens.add(value.startsWith("'") ? value : value.toLowerCase(Locale.ROOT));
            }
            require(end == sql.length(), "Unsupported CHECK suffix");
        }

        String parse() {
            String value = expr(0);
            require(index == tokens.size(), "Unexpected CHECK tokens");
            return value;
        }

        String peek() {
            return index < tokens.size() ? tokens.get(index) : "";
        }

        boolean take(String token) {
            if (peek().equals(token)) {
                index++;
                return true;
            }
            return false;
        }

        void need(String token) {
            require(take(token), "Malformed CHECK expression");
        }

        String expr(int min) {
            String left = prefix();
            while (true) {
                String op = peek();
                int priority =
                        switch (op) {
                            case "or" -> 1;
                            case "and" -> 2;
                            case "=", "<>", ">", ">=", "<", "<=", "in", "is" -> 3;
                            case "+", "-" -> 4;
                            case "*", "/" -> 5;
                            default -> -1;
                        };
                if (priority < min) break;
                index++;
                if (op.equals("in")) {
                    need("(");
                    var args = new ArrayList<String>();
                    do {
                        args.add(expr(0));
                    } while (take(","));
                    need(")");
                    left = "in(" + left + "," + String.join(",", args) + ")";
                } else if (op.equals("is")) {
                    boolean not = take("not");
                    need("null");
                    left = "is" + (not ? "not" : "") + "null(" + left + ")";
                } else left = op + "(" + left + "," + expr(priority + 1) + ")";
            }
            return left;
        }

        String prefix() {
            if (take("(")) {
                String value = expr(0);
                need(")");
                return value;
            }
            if (take("not")) return "not(" + expr(3) + ")";
            if (take("binary")) return "binary(" + prefix() + ")";
            require(index < tokens.size(), "Missing CHECK operand");
            String value = tokens.get(index++);
            require(
                    value.matches("[a-z_][a-z_0-9.]*|[0-9]+|'(?:''|[^'])*'"),
                    "Invalid CHECK operand");
            if (take("(")) {
                var args = new ArrayList<String>();
                if (!take(")")) {
                    do {
                        args.add(expr(0));
                    } while (take(","));
                    need(")");
                }
                return value + "(" + String.join(",", args) + ")";
            }
            return value;
        }
    }

    private static Map<String, Object> single(List<Map<String, Object>> rows, String... pairs) {
        var result =
                rows.stream()
                        .filter(
                                r -> {
                                    for (int i = 0; i < pairs.length; i += 2)
                                        if (!pairs[i + 1].equals(text(r, pairs[i]))) return false;
                                    return true;
                                })
                        .toList();
        require(result.size() == 1, "Required metadata absent or ambiguous");
        return result.getFirst();
    }

    private static Object value(Map<String, Object> row, String key) {
        return row.entrySet().stream()
                .filter(e -> e.getKey().equalsIgnoreCase(key))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    private static String text(Map<String, Object> row, String key) {
        return String.valueOf(value(row, key));
    }

    private static long number(Map<String, Object> row, String key) {
        Object v = value(row, key);
        return v instanceof Number n ? n.longValue() : Boolean.TRUE.equals(v) ? 1 : 0;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }
}
