package com.sporthub.config;

import java.util.*;
import java.util.regex.*;
import static com.sporthub.config.WorkflowSchemaModel.require;

final class TournamentResultSchemaModel {
    static final Set<String> TABLES =
            Set.of(
                    "tournament_fair_play_reports",
                    "tournament_fair_play_receipts",
                    "tournament_match_states",
                    "tournament_match_commands",
                    "tournament_match_actual_players",
                    "tournament_match_participant_links",
                    "tournament_match_qualifications",
                    "tournament_match_progressions",
                    "tournament_match_receipts");
    static final Set<String> ADDITIVE_KEYS =
            Set.of(
                    "uk_result_start_scope",
                    "uk_result_fixture_scope",
                    "uk_result_participant_scope");
    static final String RETIRED = "tr_start_match_guard", REPLACEMENT = "tr_result_match_guard";
    final WorkflowSchemaModel model;
    final Set<String> newTriggers, defaultForeignKeys, simpleTriggers, allTriggers;

    TournamentResultSchemaModel(Map<String, byte[]> orderedPrefix, String v11) {

        String syntax = v11.replace("FOREIGN KEY(", "FOREIGN KEY (");
        var fk =
                Pattern.compile(
                        "(?is)(CONSTRAINT (\\w+)\\s+FOREIGN KEY\\s*\\([^)]*\\)\\s+REFERENCES \\w+\\([^)]*\\))");
        var defaults = new LinkedHashSet<String>();
        var fm = fk.matcher(syntax);
        StringBuffer expanded = new StringBuffer();
        while (fm.find()) {
            defaults.add(fm.group(2));
            fm.appendReplacement(
                    expanded,
                    Matcher.quoteReplacement(
                            fm.group(1).replaceAll("\\s+", " ")
                                    + " ON UPDATE RESTRICT ON DELETE RESTRICT"));
        }
        fm.appendTail(expanded);
        syntax = expanded.toString();
        defaultForeignKeys = Set.copyOf(defaults);
        require(defaultForeignKeys.size() == 31);

        syntax =
                Pattern.compile(
                                "(?is)(CREATE TRIGGER \\w+ BEFORE (?:INSERT|UPDATE|DELETE) ON \\w+ FOR EACH ROW\\s*)(SIGNAL .*?;)\\s*\\$\\$")
                        .matcher(syntax)
                        .replaceAll(
                                m ->
                                        Matcher.quoteReplacement(
                                                m.group(1) + "BEGIN " + m.group(2) + " END$$"));
        model = WorkflowSchemaModel.extension(new TreeMap<>(), syntax);
        require(
                model.tables.entrySet().stream()
                        .filter(e -> e.getValue().exact)
                        .map(Map.Entry::getKey)
                        .collect(java.util.stream.Collectors.toSet())
                        .equals(TABLES));
        require(
                model.tables.values().stream().mapToInt(t -> t.fks.size()).sum() == 31
                        && model.tables.values().stream().mapToInt(t -> t.checks.size()).sum()
                                == 17);
        model.triggers.clear();
        var triggerNames = new LinkedHashSet<String>();
        var singles = new HashSet<String>();
        var scripts = new ArrayList<String>();
        orderedPrefix
                .values()
                .forEach(b -> scripts.add(new String(b, java.nio.charset.StandardCharsets.UTF_8)));
        scripts.add(v11);
        Set<String> finalNames = new HashSet<>();
        List<WorkflowSchemaModel.Trigger> installed = new ArrayList<>();
        Pattern operations =
                Pattern.compile(
                        "(?is)CREATE TRIGGER (\\w+) (BEFORE|AFTER) (INSERT|UPDATE|DELETE) ON (\\w+) FOR EACH ROW\\s*(?:FOLLOWS (\\w+)\\s*)?(.*?)\\$\\$|DROP TRIGGER (\\w+)\\s*;");
        for (String script : scripts) {
            var m = operations.matcher(script);
            while (m.find()) {
                if (m.group(7) != null) {
                    require(m.group(7).equals(RETIRED) && finalNames.remove(RETIRED));
                    installed.removeIf(t -> t.name().equals(RETIRED));
                    continue;
                }
                String name = m.group(1),
                        table = m.group(4),
                        event = m.group(3),
                        body = m.group(6).strip();
                require(m.group(2).equals("BEFORE") && finalNames.add(name));
                var group =
                        installed.stream()
                                .filter(t -> t.table().equals(table) && t.event().equals(event))
                                .toList();
                if (m.group(5) != null)
                    require(!group.isEmpty() && group.getLast().name().equals(m.group(5)));
                if (script.equals(v11)) {
                    require(triggerNames.add(name));
                    if (body.startsWith("SIGNAL ")) {
                        singles.add(name);
                        body = singleStatement(body);
                    }
                }
                installed.add(
                        new WorkflowSchemaModel.Trigger(
                                name, table, event, body, group.size() + 1));
            }
        }
        var actionOrder = new HashMap<String, Integer>();
        for (var t : installed) {
            int order = actionOrder.merge(t.table() + ":" + t.event(), 1, Integer::sum);
            if (model.tables.containsKey(t.table()))
                model.triggers.add(
                        new WorkflowSchemaModel.Trigger(
                                t.name(), t.table(), t.event(), t.body(), order));
        }
        newTriggers = Set.copyOf(triggerNames);
        simpleTriggers = Set.copyOf(singles);
        allTriggers = Set.copyOf(finalNames);
        require(
                newTriggers.size() == 31
                        && newTriggers.contains(REPLACEMENT)
                        && !allTriggers.contains(RETIRED));
    }

    static String singleStatement(String body) {
        String s = body.strip();
        return s.endsWith(";") ? s.substring(0, s.length() - 1).stripTrailing() : s;
    }
}
