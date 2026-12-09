package com.sporthub.config;

import java.util.*;
import java.util.regex.*;

final class WorkflowSchemaModel {
    record Column(
            String type,
            boolean nullable,
            String extra,
            String collation,
            String defaultValue,
            String generated) {}

    record Key(List<String> columns, boolean unique) {}

    record ForeignKey(List<String> columns, String parent, List<String> parentColumns) {}

    record Trigger(String name, String table, String event, String body, int order) {}

    static final class Table {
        final boolean exact;
        String tableCollation = "utf8mb4_0900_ai_ci";
        final Map<String, Column> columns = new LinkedHashMap<>();
        final Map<String, Key> keys = new LinkedHashMap<>();
        final Map<String, ForeignKey> fks = new LinkedHashMap<>();
        final Map<String, String> checks = new LinkedHashMap<>();

        Table(boolean exact) {
            this.exact = exact;
        }
    }

    final Map<String, Table> tables = new LinkedHashMap<>();
    final List<Trigger> triggers = new ArrayList<>();

    WorkflowSchemaModel(SortedMap<String, String> sources) {
        WorkflowTriggerInventory.verify(
                sources.get(SeasonRegistrationCandidate.V8),
                sources.get(SeasonRegistrationCandidate.V9));
        for (String script :
                List.of(SeasonRegistrationCandidate.V8, SeasonRegistrationCandidate.V9)) {
            String sql = sources.get(script).replaceAll("(?m)--[^\\r\\n]*", "");
            var creates = Pattern.compile("(?is)CREATE TABLE (\\w+)\\s*\\(").matcher(sql);
            while (creates.find()) {
                String name = creates.group(1);
                int open = creates.end() - 1, end = closing(sql, open);
                Table table = new Table(true);
                require(tables.put(name, table) == null);
                for (String item : split(sql.substring(open + 1, end))) part(table, item, false);
            }
            var alters = Pattern.compile("(?is)ALTER TABLE (\\w+)\\s+(.*?);").matcher(sql);
            while (alters.find()) {
                Table table = tables.computeIfAbsent(alters.group(1), k -> new Table(false));
                for (String item : split(alters.group(2))) part(table, item, true);
            }
        }

        for (var table : tables.values())
            for (var entry : table.fks.entrySet()) {
                var columns = entry.getValue().columns();
                boolean covered =
                        table.keys.values().stream()
                                .anyMatch(
                                        k ->
                                                k.columns().size() >= columns.size()
                                                        && k.columns()
                                                                .subList(0, columns.size())
                                                                .equals(columns));
                if (!covered) table.keys.put(entry.getKey(), new Key(columns, false));
            }
        var order = new HashMap<String, Integer>();

        for (String source : sources.values()) {
            var matcher =
                    Pattern.compile(
                                    "(?is)CREATE TRIGGER (\\w+) (BEFORE|AFTER) (INSERT|UPDATE|DELETE) ON (\\w+) FOR EACH ROW\\s*(?:FOLLOWS (\\w+)\\s*)?(BEGIN.*?)\\$\\$")
                            .matcher(source);
            while (matcher.find())
                if (tables.containsKey(matcher.group(4))) {
                    require(matcher.group(2).equals("BEFORE"));
                    String group = matcher.group(4) + ":" + matcher.group(3);
                    int next = order.merge(group, 1, Integer::sum);
                    if (matcher.group(5) != null)
                        require(
                                triggers.stream()
                                        .anyMatch(
                                                t ->
                                                        t.name().equals(matcher.group(5))
                                                                && t.table()
                                                                        .equals(matcher.group(4))
                                                                && t.event()
                                                                        .equals(matcher.group(3))
                                                                && t.order() == next - 1));
                    triggers.add(
                            new Trigger(
                                    matcher.group(1),
                                    matcher.group(4),
                                    matcher.group(3),
                                    matcher.group(6),
                                    next));
                }
        }
        require(
                tables.values().stream().filter(t -> t.exact).count() == 13
                        && triggers.size() > 20);
    }

    private WorkflowSchemaModel() {}

    static WorkflowSchemaModel extension(SortedMap<String, String> prefix, String extension) {
        var model = new WorkflowSchemaModel();
        String sql = extension.replaceAll("(?m)--[^\\r\\n]*", "");
        var creates = Pattern.compile("(?is)CREATE TABLE (\\w+)\\s*\\(").matcher(sql);
        while (creates.find()) {
            int open = creates.end() - 1;
            var table = new Table(true);
            require(model.tables.put(creates.group(1), table) == null);
            for (String item : split(sql.substring(open + 1, closing(sql, open))))
                part(table, item, false);
        }
        var alters = Pattern.compile("(?is)ALTER TABLE (\\w+)\\s+(.*?);").matcher(sql);
        while (alters.find()) {
            var table = model.tables.computeIfAbsent(alters.group(1), k -> new Table(false));
            for (String item : split(alters.group(2))) part(table, item, true);
        }
        for (var table : model.tables.values())
            for (var e : table.fks.entrySet())
                if (table.keys.values().stream()
                        .noneMatch(
                                k ->
                                        k.columns().size() >= e.getValue().columns().size()
                                                && k.columns()
                                                        .subList(0, e.getValue().columns().size())
                                                        .equals(e.getValue().columns())))
                    table.keys.put(e.getKey(), new Key(e.getValue().columns(), false));
        var touched =
                Pattern.compile(
                                "(?is)CREATE TRIGGER \\w+ BEFORE (?:INSERT|UPDATE|DELETE) ON (\\w+)")
                        .matcher(extension);
        while (touched.find())
            model.tables.computeIfAbsent(touched.group(1), k -> new Table(false));
        var all = new ArrayList<>(prefix.values());
        all.add(extension);
        var orders = new HashMap<String, Integer>();
        var seen = new HashSet<String>();
        for (String script : all) {
            var m =
                    Pattern.compile(
                                    "(?is)CREATE TRIGGER (\\w+) BEFORE (INSERT|UPDATE|DELETE) ON (\\w+) FOR EACH ROW\\s*(?:FOLLOWS (\\w+)\\s*)?(BEGIN.*?)\\$\\$")
                            .matcher(script);
            while (m.find())
                if (model.tables.containsKey(m.group(3))) {
                    require(seen.add(m.group(1)));
                    int order = orders.merge(m.group(3) + ":" + m.group(2), 1, Integer::sum);
                    if (m.group(4) != null)
                        require(
                                model.triggers.stream()
                                        .anyMatch(
                                                t ->
                                                        t.name().equals(m.group(4))
                                                                && t.table().equals(m.group(3))
                                                                && t.event().equals(m.group(2))
                                                                && t.order() == order - 1));
                    model.triggers.add(
                            new Trigger(m.group(1), m.group(3), m.group(2), m.group(5), order));
                }
        }
        return model;
    }

    private static void part(Table table, String original, boolean alter) {
        String item = original.strip();
        boolean modify = alter && item.startsWith("MODIFY ");
        if (alter) {
            require(item.startsWith("ADD ") || modify);
            item = item.substring(modify ? 7 : 4);
            if (item.startsWith("COLUMN ")) item = item.substring(7);
        }
        var column =
                Pattern.compile(
                                "(?is)^(\\w+) (BIGINT|INT|VARCHAR\\(\\d+\\)|CHAR\\(\\d+\\)|BOOLEAN|DATE|DATETIME\\(6\\)|DECIMAL\\(\\d+,\\d+\\)|ENUM\\('[^']*'(?:,'[^']*')*\\)|JSON|TEXT|LONGTEXT|MEDIUMBLOB)\\s+(.*)$")
                        .matcher(item);
        if (column.matches()) {
            String type = column.group(2).toLowerCase(Locale.ROOT), tail = column.group(3);
            boolean generated = tail.contains("GENERATED ALWAYS");
            String generation = "";
            if (generated) {
                int open = tail.indexOf('(');
                generation = tail.substring(open + 1, closing(tail, open));
            }
            var def = Pattern.compile("(?i)DEFAULT ('[^']*'|[0-9.]+|NULL)").matcher(tail);
            String defaultValue = def.find() ? def.group(1) : null;
            if (defaultValue != null && defaultValue.equalsIgnoreCase("NULL")) defaultValue = null;
            if (defaultValue != null && defaultValue.startsWith("'"))
                defaultValue = defaultValue.substring(1, defaultValue.length() - 1);
            if (modify) {
                require(!table.exact || table.columns.containsKey(column.group(1)));
                require(!Pattern.compile("(?i)\\s+(FIRST|AFTER\\s+\\w+)\\s*$").matcher(tail).find());
            } else {
                require(!table.columns.containsKey(column.group(1)));
            }
            // MySQL preserves the ordinal for MODIFY without FIRST or AFTER.
            table.columns.put(
                                    column.group(1),
                                    new Column(
                                            type,
                                            !tail.contains("NOT NULL"),
                                            generated
                                                    ? "VIRTUAL GENERATED"
                                                    : tail.contains("AUTO_INCREMENT")
                                                            ? "auto_increment"
                                                            : "",
                                            type.startsWith("char")
                                                            || type.startsWith("varchar")
                                                            || type.endsWith("text")
                                                            || type.startsWith("enum(")
                                                    ? tail.contains("ascii_bin")
                                                            ? "ascii_bin"
                                                            : "utf8mb4_0900_ai_ci"
                                                    : null,
                                            defaultValue,
                                            generation));
            return;
        }
        var key =
                Pattern.compile(
                                "(?is)^(?:CONSTRAINT (\\w+) UNIQUE|UNIQUE KEY (\\w+)|INDEX (\\w+)|ADD INDEX (\\w+)|PRIMARY KEY)\\s*\\(([^)]+)\\)$")
                        .matcher(item);
        if (key.matches()) {
            String name =
                    item.startsWith("PRIMARY")
                            ? "PRIMARY"
                            : key.group(1) != null
                                    ? key.group(1)
                                    : key.group(2) != null
                                            ? key.group(2)
                                            : key.group(3) != null ? key.group(3) : key.group(4);
            require(
                    table.keys.put(
                                    name,
                                    new Key(
                                            names(key.group(5)),
                                            item.startsWith("PRIMARY")
                                                    || item.startsWith("UNIQUE")
                                                    || key.group(1) != null))
                            == null);
            return;
        }
        var fk =
                Pattern.compile(
                                "(?is)^CONSTRAINT (\\w+) FOREIGN KEY \\(([^)]+)\\)\\s+REFERENCES (\\w+)\\(([^)]+)\\)\\s+ON UPDATE RESTRICT ON DELETE RESTRICT$")
                        .matcher(item);
        if (fk.matches()) {
            require(
                    table.fks.put(
                                    fk.group(1),
                                    new ForeignKey(
                                            names(fk.group(2)), fk.group(3), names(fk.group(4))))
                            == null);
            return;
        }
        var check = Pattern.compile("(?is)^CONSTRAINT (\\w+) CHECK\\s*\\((.*)\\)$").matcher(item);
        if (check.matches()) {
            require(table.checks.put(check.group(1), check.group(2)) == null);
            return;
        }
        throw new IllegalStateException("UNRECOGNIZED_PINNED_SCHEMA_ITEM");
    }

    static List<String> names(String value) {
        return Arrays.stream(value.split(",")).map(String::strip).toList();
    }

    static int closing(String sql, int opening) {
        int depth = 0;
        boolean quoted = false;
        for (int i = opening; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (c == '\'') {
                if (quoted && i + 1 < sql.length() && sql.charAt(i + 1) == '\'') {
                    i++;
                    continue;
                }
                quoted = !quoted;
            }
            if (!quoted) {
                if (c == '(') depth++;
                if (c == ')' && --depth == 0) return i;
            }
        }
        throw new IllegalStateException("MALFORMED_SCHEMA_SOURCE");
    }

    private static List<String> split(String value) {
        var result = new ArrayList<String>();
        boolean quoted = false;
        int depth = 0, start = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\'') quoted = !quoted;
            if (!quoted) {
                if (c == '(') depth++;
                if (c == ')') depth--;
                if (c == ',' && depth == 0) {
                    result.add(value.substring(start, i));
                    start = i + 1;
                }
            }
        }
        result.add(value.substring(start));
        return result;
    }

    static void require(boolean okay) {
        if (!okay) throw new IllegalStateException("WORKFLOW_SCHEMA_REJECTED");
    }
}
