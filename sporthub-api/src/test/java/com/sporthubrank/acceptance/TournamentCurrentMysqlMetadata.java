package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.TournamentCurrentMysqlSupport.*;
import java.util.*;
import java.util.function.Function;
import java.util.regex.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;

final class TournamentCurrentMysqlMetadata {
    record Col(
            String type,
            boolean nullable,
            String extra,
            String defaultValue,
            String collation,
            String generated,
            int ordinal) {}

    record Key(String name, List<String> columns, boolean unique) {}

    record Fk(
            String name,
            List<String> columns,
            String parent,
            List<String> parentColumns,
            String update,
            String delete) {}

    static final class Table {
        final String name;
        final Map<String, Col> columns = new LinkedHashMap<>();
        final Map<String, Key> keys = new LinkedHashMap<>();
        final Map<String, Fk> fks = new LinkedHashMap<>();
        final Map<String, String> checks = new LinkedHashMap<>();

        Table(String name) {
            this.name = name;
        }
    }

    record Trigger(
            String name, String event, String table, String follows, String body, int order) {}

    record Model(Map<String, Table> tables, List<Trigger> triggers, Map<String, String> views) {}

    static Model model(SortedMap<String, byte[]> sources) {
        return model(sources, 9);
    }

    static Model model(SortedMap<String, byte[]> sources, int stage) {
        sourceInventory(sources);
        require(Set.of(7, 8, 9).contains(stage), "EXACT_STAGE_REQUIRED");
        var tables = new LinkedHashMap<String, Table>();
        var triggers = new ArrayList<Trigger>();
        var views = new LinkedHashMap<String, String>();
        var names = new HashSet<String>();
        for (var entry : sources.entrySet()) {
            int version =
                    Integer.parseInt(entry.getKey().substring(1, entry.getKey().indexOf('_')));
            if (version > stage) continue;
            for (String raw : statements(new String(entry.getValue(), StandardCharsets.UTF_8))) {
                String statement = raw.replace(String.valueOf((char) 96), "");
                var create =
                        Pattern.compile("(?is)^CREATE TABLE (?:IF NOT EXISTS )?(\\w+)\\s*\\(")
                                .matcher(statement);
                if (create.find()) {
                    int open = create.end() - 1;
                    var t = new Table(create.group(1));
                    require(tables.put(t.name, t) == null, "DUPLICATE_SOURCE_TABLE");
                    for (String item : split(statement.substring(open + 1, close(statement, open))))
                        part(t, item);
                    continue;
                }
                var alter = Pattern.compile("(?is)^ALTER TABLE (\\w+)\\s+(.*)$").matcher(statement);
                if (alter.matches()) {
                    Table t = tables.get(alter.group(1));
                    require(t != null, "UNKNOWN_ALTER_TARGET");
                    for (String item : split(alter.group(2))) {
                        require(item.strip().startsWith("ADD "), "UNSUPPORTED_ALTER");
                        part(t, item.strip().substring(4).replaceFirst("^COLUMN ", ""));
                    }
                    continue;
                }
                var trigger =
                        Pattern.compile(
                                        "(?is)^CREATE TRIGGER (\\w+) BEFORE (INSERT|UPDATE|DELETE) ON (\\w+) FOR EACH ROW\\s*(?:FOLLOWS (\\w+)\\s*)?(BEGIN.*END)$")
                                .matcher(statement);
                if (trigger.matches()) {
                    require(names.add(trigger.group(1)), "DUPLICATE_TRIGGER");
                    String group = trigger.group(3) + ":" + trigger.group(2);
                    var previous =
                            triggers.stream()
                                    .filter(t -> (t.table() + ":" + t.event()).equals(group))
                                    .toList();
                    if (trigger.group(4) != null)
                        require(
                                !previous.isEmpty()
                                        && previous.getLast().name().equals(trigger.group(4)),
                                "TRIGGER_ORDER_MISMATCH");
                    triggers.add(
                            new Trigger(
                                    trigger.group(1),
                                    trigger.group(2),
                                    trigger.group(3),
                                    trigger.group(4),
                                    trigger.group(5),
                                    previous.size() + 1));
                    continue;
                }
                var view =
                        Pattern.compile(
                                        "(?is)^CREATE SQL SECURITY DEFINER VIEW (\\w+) AS\\s*(SELECT.*)$")
                                .matcher(statement);
                if (view.matches()) {
                    require(views.put(view.group(1), view.group(2)) == null, "DUPLICATE_VIEW");
                    continue;
                }
                require(
                        version == 3
                                && statement.startsWith(
                                        "UPDATE court_schedules SET available = is_active WHERE is_active IS NOT NULL"),
                        "UNSUPPORTED_PINNED_STATEMENT");
            }
        }

        for (Table t : tables.values())
            for (Fk fk : t.fks.values())
                if (t.keys.values().stream()
                        .noneMatch(
                                k ->
                                        k.columns().size() >= fk.columns().size()
                                                && k.columns()
                                                        .subList(0, fk.columns().size())
                                                        .equals(fk.columns())))
                    t.keys.put(fk.name(), new Key(fk.name(), fk.columns(), false));
        return new Model(
                Collections.unmodifiableMap(tables),
                List.copyOf(triggers),
                Collections.unmodifiableMap(views));
    }

    private static void part(Table t, String value) {
        String s = value.strip();
        var column =
                Pattern.compile(
                                "(?is)^(\\w+)\\s+(bigint|int|boolean|bit\\(1\\)|double|date|time\\(6\\)|datetime\\(6\\)|varchar\\(\\d+\\)|char\\(\\d+\\)|decimal\\(\\d+,\\d+\\)|enum\\([^)]*\\)|json|tinytext|text|longtext)\\s*(.*)$")
                        .matcher(s);
        if (column.matches()) {
            String name = column.group(1), type = column.group(2), tail = column.group(3);
            type =
                    type.startsWith("enum")
                            ? "enum" + type.substring(4)
                            : type.toLowerCase(Locale.ROOT);
            if (type.equals("boolean")) type = "tinyint(1)";
            boolean generated = tail.contains("GENERATED ALWAYS");
            String generation = "";
            if (generated) {
                int start = tail.indexOf('(');
                generation = tail.substring(start + 1, close(tail, start));
            }
            var def =
                    Pattern.compile("(?i)DEFAULT\\s+(b'[01]+'|'(?:''|[^'])*'|[-0-9.]+|NULL)")
                            .matcher(tail);
            String defaults = def.find() ? def.group(1) : null;
            if ("NULL".equalsIgnoreCase(defaults)) defaults = null;
            else if (defaults != null && defaults.startsWith("'"))
                defaults = defaults.substring(1, defaults.length() - 1);
            boolean text =
                    type.startsWith("varchar")
                            || type.startsWith("char")
                            || type.startsWith("enum")
                            || type.endsWith("text");
            String collation =
                    text ? tail.contains("ascii_bin") ? "ascii_bin" : "utf8mb4_0900_ai_ci" : null;
            require(
                    t.columns.put(
                                    name,
                                    new Col(
                                            type,
                                            !tail.toUpperCase(Locale.ROOT).contains("NOT NULL")
                                                    && !tail.contains("PRIMARY KEY"),
                                            generated
                                                    ? "VIRTUAL GENERATED"
                                                    : tail.contains("AUTO_INCREMENT")
                                                            ? "auto_increment"
                                                            : "",
                                            defaults,
                                            collation,
                                            generation,
                                            t.columns.size() + 1))
                            == null,
                    "DUPLICATE_COLUMN");
            if (tail.contains("PRIMARY KEY")) putKey(t, new Key("PRIMARY", List.of(name), true));
            return;
        }
        var key =
                Pattern.compile(
                                "(?is)^(?:CONSTRAINT (\\w+) UNIQUE|UNIQUE KEY (\\w+)|KEY (\\w+)|INDEX (\\w+)|PRIMARY KEY)\\s*\\(([^)]+)\\)$")
                        .matcher(s);
        if (key.matches()) {
            String name =
                    s.startsWith("PRIMARY")
                            ? "PRIMARY"
                            : key.group(1) != null
                                    ? key.group(1)
                                    : key.group(2) != null
                                            ? key.group(2)
                                            : key.group(3) != null ? key.group(3) : key.group(4);
            putKey(
                    t,
                    new Key(
                            name,
                            names(key.group(5)),
                            s.startsWith("PRIMARY")
                                    || s.startsWith("UNIQUE")
                                    || key.group(1) != null));
            return;
        }
        var fk =
                Pattern.compile(
                                "(?is)^CONSTRAINT (\\w+) FOREIGN KEY\\s*\\(([^)]+)\\)\\s*REFERENCES (\\w+)\\s*\\(([^)]+)\\)(.*)$")
                        .matcher(s);
        if (fk.matches()) {
            String tail = fk.group(5);
            var u =
                    Pattern.compile("ON UPDATE (RESTRICT|CASCADE|NO ACTION|SET NULL)")
                            .matcher(tail);
            var d =
                    Pattern.compile("ON DELETE (RESTRICT|CASCADE|NO ACTION|SET NULL)")
                            .matcher(tail);
            require(
                    t.fks.put(
                                    fk.group(1),
                                    new Fk(
                                            fk.group(1),
                                            names(fk.group(2)),
                                            fk.group(3),
                                            names(fk.group(4)),
                                            u.find() ? u.group(1) : "RESTRICT",
                                            d.find() ? d.group(1) : "RESTRICT"))
                            == null,
                    "DUPLICATE_FK");
            return;
        }
        var check = Pattern.compile("(?is)^CONSTRAINT (\\w+) CHECK\\s*\\((.*)\\)$").matcher(s);
        if (check.matches()) {
            require(t.checks.put(check.group(1), check.group(2)) == null, "DUPLICATE_CHECK");
            return;
        }
        throw new IllegalStateException(
                "UNRECOGNIZED_PINNED_SCHEMA_ITEM:" + t.name + ":" + s.split(" ")[0]);
    }

    private static void putKey(Table t, Key k) {
        require(t.keys.put(k.name(), k) == null, "DUPLICATE_KEY");
    }

    static List<String> names(String text) {
        return Arrays.stream(text.split(",")).map(String::strip).toList();
    }

    static int close(String s, int start) {
        int n = 0;
        boolean quote = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'') {
                if (quote && i + 1 < s.length() && s.charAt(i + 1) == '\'') {
                    i++;
                    continue;
                }
                quote = !quote;
            }
            if (!quote) {
                if (c == '(') n++;
                if (c == ')' && --n == 0) return i;
            }
        }
        throw new IllegalStateException("UNBALANCED_SOURCE");
    }

    static List<String> split(String s) {
        var result = new ArrayList<String>();
        int n = 0, start = 0;
        boolean q = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'') q = !q;
            if (!q) {
                if (c == '(') n++;
                if (c == ')') n--;
                if (c == ',' && n == 0) {
                    result.add(s.substring(start, i));
                    start = i + 1;
                }
            }
        }
        result.add(s.substring(start));
        return result;
    }

    static List<String> statements(String sql) {
        sql = sql.replace("\r\n", "\n");
        String delimiter = ";";
        var result = new ArrayList<String>();
        var current = new StringBuilder();
        boolean quote = false, identifier = false;
        for (String line : sql.split("\n", -1)) {
            if (!quote && !identifier && line.strip().startsWith("DELIMITER ")) {
                require(current.toString().isBlank(), "BAD_DELIMITER_BOUNDARY");
                String next = line.strip().substring(10).strip();
                require(
                        next.equals("$$") && delimiter.equals(";")
                                || next.equals(";") && delimiter.equals("$$"),
                        "BAD_DELIMITER");
                delimiter = next;
                current.setLength(0);
                continue;
            }
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (!quote
                        && !identifier
                        && c == '-'
                        && i + 1 < line.length()
                        && line.charAt(i + 1) == '-') break;
                if (!quote && !identifier && line.startsWith(delimiter, i)) {
                    require(!current.toString().isBlank(), "EMPTY_STATEMENT");
                    result.add(current.toString().strip());
                    current.setLength(0);
                    i += delimiter.length() - 1;
                    continue;
                }
                current.append(c);
                if (c == '\'' && !identifier) {
                    if (quote && i + 1 < line.length() && line.charAt(i + 1) == '\'') {
                        current.append(line.charAt(++i));
                        continue;
                    }
                    quote = !quote;
                } else if (c == 96 && !quote) identifier = !identifier;
            }
            current.append('\n');
        }
        require(
                !quote && !identifier && delimiter.equals(";") && current.toString().isBlank(),
                "INCOMPLETE_SQL");
        return result;
    }

    static void verify(DataSource ds, SortedMap<String, byte[]> source) {
        verify(new JdbcTemplate(ds)::queryForList, model(source));
    }

    static void verify(Function<String, List<Map<String, Object>>> query, Model model) {
        var tables =
                query.apply(
                        "SELECT TABLE_NAME,TABLE_TYPE,ENGINE,TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()");
        Set<String> expected = new HashSet<>(model.tables().keySet());
        expected.addAll(model.views().keySet());
        expected.add("flyway_schema_history");
        require(
                tables.stream()
                                .map(r -> text(r, "TABLE_NAME"))
                                .collect(java.util.stream.Collectors.toSet())
                                .equals(expected)
                        && tables.size() == expected.size(),
                "EXACT_TABLE_VIEW_INVENTORY_REQUIRED");
        var columns =
                query.apply(
                        "SELECT TABLE_NAME,COLUMN_NAME,ORDINAL_POSITION,COLUMN_TYPE,IS_NULLABLE,COLUMN_DEFAULT,DATETIME_PRECISION,EXTRA,COLLATION_NAME,GENERATION_EXPRESSION FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()");
        var indexes =
                query.apply(
                        "SELECT TABLE_NAME,INDEX_NAME,COLUMN_NAME,SEQ_IN_INDEX,NON_UNIQUE,SUB_PART,EXPRESSION,INDEX_TYPE,IS_VISIBLE FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() ORDER BY TABLE_NAME,INDEX_NAME,SEQ_IN_INDEX");
        var fks =
                query.apply(
                        "SELECT k.TABLE_NAME,k.CONSTRAINT_NAME,k.COLUMN_NAME,k.ORDINAL_POSITION,k.REFERENCED_TABLE_SCHEMA,k.REFERENCED_TABLE_NAME,k.REFERENCED_COLUMN_NAME,r.UPDATE_RULE,r.DELETE_RULE FROM information_schema.KEY_COLUMN_USAGE k JOIN information_schema.REFERENTIAL_CONSTRAINTS r ON r.CONSTRAINT_SCHEMA=k.CONSTRAINT_SCHEMA AND r.TABLE_NAME=k.TABLE_NAME AND r.CONSTRAINT_NAME=k.CONSTRAINT_NAME WHERE k.TABLE_SCHEMA=DATABASE() AND k.REFERENCED_TABLE_NAME IS NOT NULL ORDER BY k.TABLE_NAME,k.CONSTRAINT_NAME,k.ORDINAL_POSITION");
        var checks =
                query.apply(
                        "SELECT t.TABLE_NAME,t.CONSTRAINT_NAME,t.ENFORCED,c.CHECK_CLAUSE FROM information_schema.TABLE_CONSTRAINTS t JOIN information_schema.CHECK_CONSTRAINTS c ON c.CONSTRAINT_SCHEMA=t.CONSTRAINT_SCHEMA AND c.CONSTRAINT_NAME=t.CONSTRAINT_NAME WHERE t.CONSTRAINT_SCHEMA=DATABASE() AND t.CONSTRAINT_TYPE='CHECK'");
        for (var t : model.tables().values()) {
            var table = one(tables, "TABLE_NAME", t.name);
            require(
                    "BASE TABLE".equals(text(table, "TABLE_TYPE"))
                            && "InnoDB".equals(text(table, "ENGINE"))
                            && "utf8mb4_0900_ai_ci".equals(text(table, "TABLE_COLLATION")),
                    "TABLE_STORAGE_MISMATCH");
            require(
                    select(columns, "TABLE_NAME", t.name).size() == t.columns.size(),
                    "EXACT_COLUMN_INVENTORY_REQUIRED");
            for (var e : t.columns.entrySet()) {
                var c = e.getValue();
                var actual = one(select(columns, "TABLE_NAME", t.name), "COLUMN_NAME", e.getKey());
                require(
                        c.type().equals(text(actual, "COLUMN_TYPE"))
                                && (c.nullable() ? "YES" : "NO").equals(text(actual, "IS_NULLABLE"))
                                && c.ordinal() == number(actual, "ORDINAL_POSITION")
                                && c.extra().equals(text(actual, "EXTRA")),
                        "COLUMN_SHAPE_MISMATCH");
                require(
                        Objects.equals(
                                        defaultValue(c, c.defaultValue()),
                                        defaultValue(c, value(actual, "COLUMN_DEFAULT")))
                                && Objects.equals(c.collation(), value(actual, "COLLATION_NAME")),
                        "COLUMN_DEFAULT_OR_COLLATION_MISMATCH");
                if (c.type().equals("datetime(6)") || c.type().equals("time(6)"))
                    require(
                            number(actual, "DATETIME_PRECISION") == 6,
                            "MICROSECOND_PRECISION_REQUIRED");
                require(
                        c.generated().isEmpty()
                                ? text(actual, "GENERATION_EXPRESSION").isEmpty()
                                : expr(c.generated())
                                        .equals(expr(text(actual, "GENERATION_EXPRESSION"))),
                        "GENERATED_EXPRESSION_MISMATCH");
            }
            var actualKeys = select(indexes, "TABLE_NAME", t.name);
            require(
                    actualKeys.stream().map(r -> text(r, "INDEX_NAME")).distinct().count()
                            == t.keys.size(),
                    "EXACT_INDEX_INVENTORY_REQUIRED");
            for (var key : t.keys.values()) {
                var actual = select(actualKeys, "INDEX_NAME", key.name());
                require(
                        actual.stream()
                                .map(r -> text(r, "COLUMN_NAME"))
                                .toList()
                                .equals(key.columns()),
                        "INDEX_ORDER_MISMATCH");
                for (int i = 0; i < actual.size(); i++) {
                    var r = actual.get(i);
                    require(
                            number(r, "SEQ_IN_INDEX") == i + 1
                                    && number(r, "NON_UNIQUE") == (key.unique() ? 0 : 1)
                                    && value(r, "SUB_PART") == null
                                    && value(r, "EXPRESSION") == null
                                    && "BTREE".equals(text(r, "INDEX_TYPE"))
                                    && "YES".equals(text(r, "IS_VISIBLE")),
                            "INDEX_SHAPE_MISMATCH");
                }
            }
            var actualFks = select(fks, "TABLE_NAME", t.name);
            require(
                    actualFks.size()
                            == t.fks.values().stream().mapToInt(f -> f.columns().size()).sum(),
                    "EXACT_FK_INVENTORY_REQUIRED");
            for (var fk : t.fks.values()) {
                var actual = select(actualFks, "CONSTRAINT_NAME", fk.name());
                for (int i = 0; i < fk.columns().size(); i++) {
                    require(actual.size() == fk.columns().size(), "FK_SIZE_MISMATCH");
                    var r = actual.get(i);
                    require(
                            fk.columns().get(i).equals(text(r, "COLUMN_NAME"))
                                    && fk.parentColumns()
                                            .get(i)
                                            .equals(text(r, "REFERENCED_COLUMN_NAME"))
                                    && fk.parent().equals(text(r, "REFERENCED_TABLE_NAME"))
                                    && SCHEMA.equals(text(r, "REFERENCED_TABLE_SCHEMA"))
                                    && fk.update().equals(text(r, "UPDATE_RULE"))
                                    && fk.delete().equals(text(r, "DELETE_RULE")),
                            "FK_SCOPE_ORDER_OR_ACTION_MISMATCH");
                }
            }
            var actualChecks = select(checks, "TABLE_NAME", t.name);
            require(actualChecks.size() == t.checks.size(), "EXACT_CHECK_INVENTORY_REQUIRED");
            for (var check : t.checks.entrySet()) {
                var r = one(actualChecks, "CONSTRAINT_NAME", check.getKey());
                require(
                        "YES".equals(text(r, "ENFORCED"))
                                && expr(check.getValue()).equals(expr(text(r, "CHECK_CLAUSE"))),
                        "CHECK_EXPRESSION_MISMATCH");
            }
        }
        var triggers =
                query.apply(
                        "SELECT TRIGGER_NAME,EVENT_OBJECT_TABLE,ACTION_TIMING,EVENT_MANIPULATION,ACTION_ORDER,ACTION_STATEMENT,DEFINER FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()");
        require(triggers.size() == model.triggers().size(), "EXACT_TRIGGER_INVENTORY_REQUIRED");
        for (var tr : model.triggers()) {
            var r = one(triggers, "TRIGGER_NAME", tr.name());
            require(
                    tr.table().equals(text(r, "EVENT_OBJECT_TABLE"))
                            && tr.event().equals(text(r, "EVENT_MANIPULATION"))
                            && "BEFORE".equals(text(r, "ACTION_TIMING"))
                            && number(r, "ACTION_ORDER") == tr.order()
                            && "tc_tr_migrator@%".equals(text(r, "DEFINER"))
                            && body(tr.body()).equals(body(text(r, "ACTION_STATEMENT"))),
                    "TRIGGER_BODY_ORDER_OR_DEFINER_MISMATCH");
        }
        var views =
                query.apply(
                        "SELECT TABLE_NAME,VIEW_DEFINITION,DEFINER,SECURITY_TYPE FROM information_schema.VIEWS WHERE TABLE_SCHEMA=DATABASE()");
        require(views.size() == model.views().size(), "VIEW_INVENTORY_MISMATCH");
        for (var e : model.views().entrySet()) {
            var r = one(views, "TABLE_NAME", e.getKey());
            require(
                    "DEFINER".equals(text(r, "SECURITY_TYPE"))
                            && "tc_tr_migrator@%".equals(text(r, "DEFINER"))
                            && view(e.getValue()).equals(view(text(r, "VIEW_DEFINITION"))),
                    "VIEW_SCOPE_OR_DEFINER_MISMATCH");
        }
    }

    static String view(String value) {
        var m =
                Pattern.compile(
                                "(?is)^SELECT (.*?) FROM information_schema\\.TRIGGERS (?:AS )?t WHERE (.*)$")
                        .matcher(syntax(value).strip().replaceAll("\\s+", " "));
        require(m.matches(), "VIEW_SHAPE_REJECTED");
        return body(m.group(1).replaceAll("(?i)\\bAS\\b", "")) + ":" + expr(m.group(2));
    }

    static Object defaultValue(Col column, Object value) {
        if (value == null) return null;
        String text = value.toString();
        if (column.type().matches("(?:bigint|int|tinyint\\(1\\)|double|decimal\\([0-9]+,[0-9]+\\))")
                && text.matches("-?[0-9]+(?:\\.[0-9]+)?"))
            return new java.math.BigDecimal(text).stripTrailingZeros().toPlainString();
        return text;
    }

    static Object value(Map<String, Object> row, String key) {
        for (var e : row.entrySet()) if (e.getKey().equalsIgnoreCase(key)) return e.getValue();
        return null;
    }

    static String text(Map<String, Object> row, String key) {
        return Objects.toString(value(row, key), "");
    }

    static long number(Map<String, Object> row, String key) {
        return ((Number) value(row, key)).longValue();
    }

    static List<Map<String, Object>> select(
            List<Map<String, Object>> rows, String key, String expected) {
        return rows.stream().filter(r -> expected.equals(text(r, key))).toList();
    }

    static Map<String, Object> one(List<Map<String, Object>> rows, String key, String expected) {
        var selected = select(rows, key, expected);
        require(selected.size() == 1, "METADATA_MISSING_OR_AMBIGUOUS");
        return selected.getFirst();
    }

    static String syntax(String sql) {
        sql = sql.replace(String.valueOf((char) 96), "");
        var literal = Pattern.compile("'(?:''|[^'])*'|(?i)_[a-z0-9]+(?=')").matcher(sql);
        sql =
                literal.replaceAll(
                        m -> Matcher.quoteReplacement(m.group().startsWith("_") ? "" : m.group()));
        var cast =
                Pattern.compile(
                                "'(?:''|[^'])*'|(?i)cast\\(\\s*([a-z_][\\w.]*)\\s+as\\s+char\\s+charset\\s+binary\\s*\\)")
                        .matcher(sql);
        return cast.replaceAll(
                m ->
                        Matcher.quoteReplacement(
                                m.group(1) == null ? m.group() : "BINARY " + m.group(1)));
    }

    static String body(String sql) {
        String clean = syntax(sql).replaceAll("(?m)--[^\r\n]*", "");
        var out = new StringBuilder();
        boolean quote = false;
        for (char c : clean.toCharArray()) {
            if (c == '\'') quote = !quote;
            if (quote || c == '\'') out.append(c);
            else if (!Character.isWhitespace(c)) out.append(Character.toLowerCase(c));
        }
        return out.toString();
    }

    static String expr(String sql) {
        return new Expr(syntax(sql)).parse();
    }

    static final class Expr {
        final List<String> tokens = new ArrayList<>();
        int index;

        Expr(String sql) {
            var m =
                    Pattern.compile(
                                    "\\s+|'(?:''|[^'])*'|[a-zA-Z_][a-zA-Z_0-9.]*|[0-9]+(?:\\.[0-9]+)?|<>|>=|<=|[(),=<>+*/-]")
                            .matcher(sql);
            int end = 0;
            while (m.find()) {
                require(m.start() == end, "UNSUPPORTED_METADATA_TOKEN");
                end = m.end();
                String s = m.group();
                if (!s.isBlank()) tokens.add(s.startsWith("'") ? s : s.toLowerCase(Locale.ROOT));
            }
            require(end == sql.length(), "UNSUPPORTED_METADATA_SUFFIX");
        }

        String peek() {
            return index < tokens.size() ? tokens.get(index) : "";
        }

        boolean take(String s) {
            if (peek().equals(s)) {
                index++;
                return true;
            }
            return false;
        }

        void need(String s) {
            require(take(s), "MALFORMED_METADATA_EXPRESSION");
        }

        String parse() {
            String s = read(0);
            require(index == tokens.size(), "EXTRA_METADATA_TOKENS");
            return s;
        }

        String read(int min) {
            String left = prefix();
            while (true) {
                String op = peek();
                int p =
                        switch (op) {
                            case "or" -> 1;
                            case "and" -> 2;
                            case "=", "<>", ">", ">=", "<", "<=", "in", "is", "between", "not" -> 3;
                            case "+", "-" -> 4;
                            case "*", "/" -> 5;
                            default -> -1;
                        };
                if (p < min) break;
                index++;
                if (op.equals("not")) {
                    need("in");
                    op = "notin";
                }
                if (op.equals("in") || op.equals("notin")) {
                    need("(");
                    var args = new ArrayList<String>();
                    do {
                        args.add(read(0));
                    } while (take(","));
                    need(")");
                    left = op + "(" + left + "," + String.join(",", args) + ")";
                } else if (op.equals("between")) {
                    String lo = read(4);
                    need("and");
                    String hi = read(4);
                    left = "between(" + left + "," + lo + "," + hi + ")";
                } else if (op.equals("is")) {
                    boolean not = take("not");
                    need("null");
                    left = "is" + (not ? "not" : "") + "null(" + left + ")";
                } else left = op + "(" + left + "," + read(p + 1) + ")";
            }
            return left;
        }

        String prefix() {
            if (take("-")) return "negative(" + prefix() + ")";
            if (take("cast")) {
                need("(");
                String value = read(0);
                need("as");
                need("signed");
                take("integer");
                need(")");
                return "signed(" + value + ")";
            }
            if (take("(")) {
                String s = read(0);
                need(")");
                return s;
            }
            if (take("not")) return "not(" + read(3) + ")";
            if (take("binary")) return "binary(" + prefix() + ")";
            if (take("case")) {
                var branches = new ArrayList<String>();
                while (take("when")) {
                    String condition = read(0);
                    need("then");
                    branches.add(condition + "->" + read(0));
                }
                need("else");
                String fallback = read(0);
                need("end");
                return "case(" + String.join(",", branches) + ",else=" + fallback + ")";
            }
            require(index < tokens.size(), "MISSING_METADATA_OPERAND");
            String value = tokens.get(index++);
            require(
                    value.matches("[a-z_][a-z_0-9.]*|[0-9]+(?:\\.[0-9]+)?|'(?:''|[^'])*'"),
                    "INVALID_METADATA_OPERAND");
            if (value.matches("[0-9].*"))
                value = new BigDecimal(value).stripTrailingZeros().toPlainString();
            if (take("(")) {
                var args = new ArrayList<String>();
                if (!take(")")) {
                    do {
                        args.add(read(0));
                    } while (take(","));
                    need(")");
                }
                return value + "(" + String.join(",", args) + ")";
            }
            return value;
        }
    }
}
