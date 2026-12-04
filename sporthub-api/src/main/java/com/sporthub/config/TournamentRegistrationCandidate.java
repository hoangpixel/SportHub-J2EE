package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

public final class TournamentRegistrationCandidate {
    public static final String SCRIPT = "V9__tournament_registration.sql";
    public static final String SHA256 =
            "be06f15369325a6372ad7760f21c8abff18dd47476166ee07e235ef96c74204c";

    public record Statement(String kind, String name, String table, String sql) {}

    public record Column(String type, boolean nullable, boolean generatedIdentity) {}

    public record ForeignKey(
            String name,
            String table,
            List<String> columns,
            String parent,
            List<String> parentColumns) {
        public ForeignKey {
            columns = List.copyOf(columns);
            parentColumns = List.copyOf(parentColumns);
        }
    }

    public record Schema(
            List<Statement> statements,
            Map<String, Map<String, Column>> columns,
            List<ForeignKey> foreignKeys) {
        public Schema {
            statements = List.copyOf(statements);
            foreignKeys = List.copyOf(foreignKeys);
            var copy = new LinkedHashMap<String, Map<String, Column>>();
            columns.forEach(
                    (table, fields) ->
                            copy.put(
                                    table,
                                    Collections.unmodifiableMap(new LinkedHashMap<>(fields))));
            columns = Collections.unmodifiableMap(copy);
        }
    }

    public enum History {
        REVIEWED_V8,
        REVIEWED_V9
    }

    private static final List<String> ORDER =
            List.of(
                    "ALTER TABLE tournament_teams",
                    "ALTER TABLE teams",
                    "ALTER TABLE tournaments",
                    "CREATE TABLE tournament_roster_submissions",
                    "CREATE TABLE tournament_team_members",
                    "CREATE TABLE tournament_registration_audits",
                    "CREATE TRIGGER tr_roster_submission_insert",
                    "CREATE TRIGGER tr_roster_member_insert",
                    "CREATE TRIGGER tr_roster_generation_insert",
                    "CREATE TRIGGER tr_roster_submission_freeze",
                    "CREATE TRIGGER tr_roster_submission_no_delete",
                    "CREATE TRIGGER tr_roster_member_no_update",
                    "CREATE TRIGGER tr_roster_member_no_delete",
                    "CREATE TRIGGER tr_registration_audit_no_update",
                    "CREATE TRIGGER tr_registration_audit_no_delete");

    private TournamentRegistrationCandidate() {}

    public static Schema schema(byte[] bytes) {
        require(bytes != null && bytes.length > 0, "V9_SOURCE_REQUIRED");
        String sql = new String(bytes, StandardCharsets.UTF_8);
        require(
                !sql.startsWith("\uFEFF") && sql.indexOf('\r') < 0 && sql.endsWith("\n"),
                "V9_CANONICAL_LF_REQUIRED");
        var raw = statements(sql);
        require(raw.size() == ORDER.size(), "V9_EXACT_OBJECT_COUNT_REQUIRED");
        var parsed = new ArrayList<Statement>();
        var tables = new LinkedHashMap<String, Map<String, Column>>();
        var fks = new ArrayList<ForeignKey>();
        var identities = new HashSet<String>();
        for (int i = 0; i < raw.size(); i++) {
            String statement = raw.get(i);
            var object =
                    Pattern.compile("^(ALTER TABLE|CREATE TABLE|CREATE TRIGGER) ([a-z_]+)\\b")
                            .matcher(statement);
            require(object.find(), "V9_UNEXPECTED_OBJECT");
            String kind = object.group(1), name = object.group(2), identity = kind + " " + name;
            require(identities.add(identity), "V9_DUPLICATE_OBJECT");
            require(ORDER.get(i).equals(identity), "V9_OBJECT_ORDER_REJECTED");
            String table = name;
            if (kind.equals("CREATE TRIGGER")) {
                var trigger =
                        Pattern.compile(
                                        "^CREATE TRIGGER [a-z_]+ BEFORE (INSERT|UPDATE|DELETE) ON ([a-z_]+) FOR EACH ROW(?:\\s+FOLLOWS ([a-z_]+))?\\s+BEGIN")
                                .matcher(statement);
                require(trigger.find(), "V9_TRIGGER_SCOPE_REJECTED");
                table = trigger.group(2);
                require(
                        table.equals(
                                name.startsWith("tr_registration_audit")
                                        ? "tournament_registration_audits"
                                        : name.startsWith("tr_roster_member")
                                                        || name.equals(
                                                                "tr_roster_generation_insert")
                                                ? "tournament_team_members"
                                                : "tournament_roster_submissions"),
                        "V9_TRIGGER_SCOPE_REJECTED");
                require(
                        name.equals("tr_roster_generation_insert")
                                ? "tr_roster_member_insert".equals(trigger.group(3))
                                : trigger.group(3) == null,
                        "V9_TRIGGER_ORDER_REJECTED");
            }
            if (kind.equals("CREATE TABLE")) {
                var columns = new LinkedHashMap<String, Column>();
                var fields =
                        Pattern.compile(
                                        "(?m)^    ([a-z_]+) (BIGINT|INT|VARCHAR\\(\\d+\\)|DATETIME\\(6\\))([^\\n]*)$")
                                .matcher(statement);
                while (fields.find())
                    require(
                            columns.put(
                                            fields.group(1),
                                            new Column(
                                                    fields.group(2),
                                                    !fields.group(3).contains("NOT NULL"),
                                                    fields.group(3).contains("AUTO_INCREMENT")))
                                    == null,
                            "V9_DUPLICATE_COLUMN");
                tables.put(table, columns);
                var fk =
                        Pattern.compile(
                                        "CONSTRAINT ([a-z_]+) FOREIGN KEY \\(([^)]+)\\)\\s+REFERENCES ([a-z_]+)\\(([^)]+)\\)\\s+ON UPDATE RESTRICT ON DELETE RESTRICT")
                                .matcher(statement);
                while (fk.find())
                    fks.add(
                            new ForeignKey(
                                    fk.group(1),
                                    table,
                                    names(fk.group(2)),
                                    fk.group(3),
                                    names(fk.group(4))));
            }
            parsed.add(new Statement(kind, name, table, statement));
        }
        require(
                tables.size() == 3
                        && tables.get("tournament_roster_submissions").size() == 9
                        && tables.get("tournament_team_members").size() == 10
                        && tables.get("tournament_registration_audits").size() == 14
                        && fks.size() == 9,
                "V9_SCHEMA_SHAPE_REJECTED");
        try {
            require(
                    SHA256.equals(MembershipMigrationManifest.sha(bytes)),
                    "V9_SOURCE_SHA256_MISMATCH");
        } catch (RuntimeException rejected) {
            throw rejected;
        } catch (Exception rejected) {
            throw new IllegalStateException("V9_SOURCE_REJECTED");
        }
        return new Schema(parsed, tables, fks);
    }

    public static SortedMap<String, String> inventory(Map<String, byte[]> supplied) {
        require(
                supplied != null && supplied.size() == 9 && supplied.containsKey(SCRIPT),
                "V9_EXACT_INVENTORY_REQUIRED");
        var prefix = new TreeMap<>(supplied);
        byte[] candidate = prefix.remove(SCRIPT);
        var sources = new TreeMap<>(SeasonCompatibilityCandidate.inventory(prefix));
        schema(candidate);
        parentCompatibility(sources);
        sources.put(SCRIPT, new String(candidate, StandardCharsets.UTF_8));
        return Collections.unmodifiableSortedMap(sources);
    }

    public static History history(
            Map<String, byte[]> supplied, List<SeasonCompatibilityCandidate.Applied> history) {
        var sources = inventory(supplied);
        require(
                history != null && (history.size() == 8 || history.size() == 9),
                "V9_HISTORY_SCOPE_REJECTED");
        int index = 0;
        for (var source : sources.entrySet()) {
            if (index == history.size()) break;
            var row = history.get(index++);
            require(
                    row != null
                            && row.installedRank() == index
                            && Integer.toString(index).equals(row.version())
                            && source.getKey().equals(row.script())
                            && row.success()
                            && "SQL".equals(row.type())
                            && row.checksum()
                                    == MembershipMigrationManifest.checksum(
                                            source.getKey(), source.getValue()),
                    "V9_HISTORY_REJECTED");
        }
        return history.size() == 8 ? History.REVIEWED_V8 : History.REVIEWED_V9;
    }

    private static void parentCompatibility(SortedMap<String, String> sources) {
        String core =
                sources.get("V1__core_schema.sql")
                        .replace(String.valueOf((char) 96), "")
                        .toLowerCase(Locale.ROOT);
        for (String table : List.of("teams", "tournaments", "tournament_teams", "users")) {
            var block =
                    Pattern.compile(
                                    "(?s)CREATE TABLE ".toLowerCase(Locale.ROOT)
                                            + table
                                            + " \\((.*?)\\) ENGINE=InnoDB".toLowerCase(Locale.ROOT))
                            .matcher(core);
            require(block.find(), "V9_PARENT_TABLE_REQUIRED");
            for (String column :
                    table.equals("teams") || table.equals("tournaments")
                            ? List.of("id", "sport_id")
                            : table.equals("tournament_teams")
                                    ? List.of("id", "team_id", "tournament_id")
                                    : List.of("id"))
                require(
                        Pattern.compile(
                                        "(?m)^  "
                                                + column
                                                + " bigint NOT NULL".toLowerCase(Locale.ROOT))
                                .matcher(block.group(1))
                                .find(),
                        "V9_SIGNED_PARENT_IDENTITY_REQUIRED");
        }
        String member = sources.get(MembershipMigrationManifest.SCRIPT);
        require(
                member.contains("CONSTRAINT uk_team_member_identity UNIQUE (id, team_id, user_id)"),
                "V9_MEMBERSHIP_IDENTITY_REQUIRED");
        for (String column : List.of("id", "team_id", "user_id"))
            require(
                    member.contains("    " + column + " BIGINT NOT NULL"),
                    "V9_MEMBERSHIP_TYPE_REQUIRED");
        require(
                sources.get(TournamentLocationCandidate.SCRIPT)
                        .contains("UNIQUE (id,venue_id,sport_id)"),
                "V9_V7_IDENTITY_REQUIRED");
    }

    private static List<String> names(String text) {
        return Arrays.stream(text.split(",")).map(String::strip).toList();
    }

    private static List<String> statements(String source) {
        var result = new ArrayList<String>();
        var buffer = new StringBuilder();
        String delimiter = ";";
        char quote = 0;
        for (String line : source.split("\n", -1)) {
            String trimmed = line.strip();
            if (quote == 0 && trimmed.startsWith("--")) continue;
            if (quote == 0 && trimmed.startsWith("DELIMITER ")) {
                require(buffer.toString().isBlank(), "V9_DELIMITER_INSIDE_STATEMENT");
                delimiter = trimmed.substring(10).strip();
                require(Set.of(";", "$$").contains(delimiter), "V9_UNSUPPORTED_DELIMITER");
                continue;
            }
            for (int i = 0; i < line.length(); i++) {
                char ch = line.charAt(i);
                if (quote != 0) {
                    buffer.append(ch);
                    if (ch == (char) 92 && i + 1 < line.length()) buffer.append(line.charAt(++i));
                    else if (ch == quote) {
                        if (i + 1 < line.length() && line.charAt(i + 1) == quote)
                            buffer.append(line.charAt(++i));
                        else quote = 0;
                    }
                } else if (ch == (char) 39 || ch == (char) 34 || ch == (char) 96) {
                    quote = ch;
                    buffer.append(ch);
                } else if (line.startsWith(delimiter, i)) {
                    require(!buffer.toString().isBlank(), "V9_EMPTY_STATEMENT");
                    result.add(buffer.toString().strip());
                    buffer.setLength(0);
                    i += delimiter.length() - 1;
                } else buffer.append(ch);
            }
            buffer.append('\n');
        }
        require(
                quote == 0 && buffer.toString().isBlank() && delimiter.equals(";"),
                "V9_UNTERMINATED_SOURCE");
        return List.copyOf(result);
    }

    private static void require(boolean condition, String code) {
        if (!condition) throw new IllegalStateException(code);
    }
}
