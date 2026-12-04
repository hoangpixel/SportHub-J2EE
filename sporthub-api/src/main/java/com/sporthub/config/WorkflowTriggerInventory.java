package com.sporthub.config;

import java.util.*;
import java.util.regex.*;

final class WorkflowTriggerInventory {
    static final Set<String> V9_NAMES =
            Set.of(
                    "tr_v2_nomination_insert",
                    "tr_v2_roster_insert",
                    "tr_v2_nominations_no_update",
                    "tr_v2_nominations_no_delete",
                    "tr_v2_players_no_update",
                    "tr_v2_players_no_delete",
                    "tr_registration_commands_no_update",
                    "tr_registration_commands_no_delete",
                    "tr_v2_request_review",
                    "tr_v2_roster_freeze",
                    "tr_v2_player_insert",
                    "tr_v2_binding_identity",
                    "tr_v2_binding_no_delete",
                    "tr_v2_request_no_delete",
                    "tr_v2_roster_no_delete",
                    "tr_v2_season_period_immutable",
                    "tr_v2_tournament_period",
                    "tr_v2_binding_insert",
                    "tr_v2_request_insert",
                    "tr_v2_closure_no_update",
                    "tr_v2_closure_no_delete",
                    "tr_v2_official_insert",
                    "tr_v2_official_no_update",
                    "tr_v2_official_no_delete",
                    "tr_v2_materialization_insert",
                    "tr_v2_materialization_no_update",
                    "tr_v2_materialization_no_delete",
                    "tr_v2_canonical_identity",
                    "tr_v2_canonical_no_delete");

    record Trigger(
            String name,
            String table,
            String timing,
            String event,
            String relation,
            String reference,
            String body) {}

    private WorkflowTriggerInventory() {}

    static List<Trigger> verify(String v8, String v9) {
        var all = new LinkedHashMap<String, Trigger>();
        var groups = new HashMap<String, List<String>>();
        var older = read(v8);
        var newer = read(v9);
        require(
                newer.stream()
                        .map(Trigger::name)
                        .collect(java.util.stream.Collectors.toSet())
                        .equals(V9_NAMES),
                "CANONICAL_V9_TRIGGER_INVENTORY_REQUIRED");
        for (var trigger :
                java.util.stream.Stream.concat(older.stream(), newer.stream()).toList()) {
            require(all.putIfAbsent(trigger.name(), trigger) == null, "DUPLICATE_WORKFLOW_TRIGGER");
            String group = trigger.table() + ":" + trigger.timing() + ":" + trigger.event();
            var ordered = groups.computeIfAbsent(group, k -> new ArrayList<>());
            if (trigger.reference() != null) {
                var target = all.get(trigger.reference());
                require(
                        target != null
                                && !target.name().equals(trigger.name())
                                && target.table().equals(trigger.table())
                                && target.timing().equals(trigger.timing())
                                && target.event().equals(trigger.event()),
                        "INVALID_TRIGGER_ORDER_REFERENCE");
                int index = ordered.indexOf(target.name());
                require(index >= 0, "TRIGGER_ORDER_CYCLE_OR_FORWARD_REFERENCE");
                ordered.add(index + (trigger.relation().equals("FOLLOWS") ? 1 : 0), trigger.name());
            } else ordered.add(trigger.name());
        }

        var seasonOrder = groups.get("rank_seasons:BEFORE:UPDATE");
        require(
                seasonOrder != null
                        && seasonOrder.equals(
                                List.of(
                                        "tr_rank_season_activation_proof",
                                        "tr_v2_season_period_immutable")),
                "SEASON_TRIGGER_ORDER_MISMATCH");
        var period = all.get("tr_v2_season_period_immutable");
        require(
                "FOLLOWS".equals(period.relation())
                        && "tr_rank_season_activation_proof".equals(period.reference()),
                "SEASON_TRIGGER_DEPENDENCY_REQUIRED");
        return List.copyOf(all.values());
    }

    static List<Trigger> read(String sql) {
        var triggers = new ArrayList<Trigger>();
        var names = new HashSet<String>();
        for (String statement : statements(sql)) {
            if (statement.startsWith("CREATE TRIGGER ")) {
                var match =
                        Pattern.compile(
                                        "(?is)^CREATE TRIGGER (\\w+) (BEFORE|AFTER) (INSERT|UPDATE|DELETE) ON (\\w+) FOR EACH ROW\\s*(?:(FOLLOWS|PRECEDES) (\\w+)\\s*)?(BEGIN.*END)$")
                                .matcher(statement);
                require(match.matches(), "INCOMPLETE_TRIGGER_STATEMENT");
                String name = match.group(1).toLowerCase(Locale.ROOT);
                require(names.add(name), "DUPLICATE_WORKFLOW_TRIGGER");
                triggers.add(
                        new Trigger(
                                name,
                                match.group(4).toLowerCase(Locale.ROOT),
                                match.group(2).toUpperCase(Locale.ROOT),
                                match.group(3).toUpperCase(Locale.ROOT),
                                match.group(5) == null
                                        ? null
                                        : match.group(5).toUpperCase(Locale.ROOT),
                                match.group(6) == null
                                        ? null
                                        : match.group(6).toLowerCase(Locale.ROOT),
                                match.group(7)));
            } else
                require(
                        statement.startsWith("CREATE TABLE ")
                                || statement.startsWith("ALTER TABLE "),
                        "UNEXPECTED_WORKFLOW_STATEMENT");
        }
        return List.copyOf(triggers);
    }

    static List<String> statements(String sql) {
        require(
                sql != null && !sql.contains("\r") && !sql.startsWith("\uFEFF"),
                "CANONICAL_SQL_REQUIRED");
        var result = new ArrayList<String>();
        var buffer = new StringBuilder();
        String delimiter = ";";
        boolean quoted = false, identifier = false;
        int depth = 0;
        String[] lines = sql.split("\n", -1);
        for (String line : lines) {
            String trimmed = line.strip();
            if (!quoted && !identifier && trimmed.startsWith("DELIMITER ")) {
                require(buffer.toString().isBlank() && depth == 0, "DELIMITER_INSIDE_STATEMENT");
                String next = trimmed.substring(10).strip();
                require(
                        next.equals("$$") && delimiter.equals(";")
                                || next.equals(";") && delimiter.equals("$$"),
                        "INVALID_DELIMITER_BOUNDARY");
                delimiter = next;
                buffer.setLength(0);
                continue;
            }
            for (int i = 0; i < line.length(); i++) {
                char ch = line.charAt(i);
                if (!quoted
                        && !identifier
                        && ch == '-'
                        && i + 1 < line.length()
                        && line.charAt(i + 1) == '-') break;
                if (!quoted && !identifier && line.startsWith(delimiter, i)) {
                    require(
                            depth == 0 && !buffer.toString().isBlank(),
                            "INVALID_STATEMENT_TERMINATOR");
                    result.add(buffer.toString().strip());
                    buffer.setLength(0);
                    i += delimiter.length() - 1;
                    continue;
                }
                if (!quoted && !identifier) require(ch != '$', "INVALID_DELIMITER_TOKEN");
                buffer.append(ch);
                if (ch == '\'' && !identifier) {
                    if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '\'') {
                        buffer.append(line.charAt(++i));
                        continue;
                    }
                    quoted = !quoted;
                } else if (ch == 96 && !quoted) identifier = !identifier;
                else if (!quoted && !identifier) {
                    if (ch == '(') depth++;
                    if (ch == ')') depth--;
                    require(depth >= 0, "UNBALANCED_SQL_PARENTHESES");
                }
            }
            buffer.append('\n');
        }
        require(
                !quoted
                        && !identifier
                        && depth == 0
                        && delimiter.equals(";")
                        && buffer.toString().isBlank(),
                "INCOMPLETE_SQL_STATEMENT_OR_DELIMITER");
        return List.copyOf(result);
    }

    private static void require(boolean okay, String code) {
        if (!okay) throw new IllegalStateException(code);
    }
}
