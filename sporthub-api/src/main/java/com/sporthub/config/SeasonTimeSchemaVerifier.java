package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import static com.sporthub.config.WorkflowSchemaModel.require;

public final class SeasonTimeSchemaVerifier {
    public static final String SCRIPT = "V14__season_tournament_time_window.sql";
    public static final String SHA =
            "af9b5bec180cab38d3aa44f1c95ac56c5cbf72f737427dd80b5d6737ad0730b0";

    private SeasonTimeSchemaVerifier() {}

    public static byte[] source() {
        try (var in =
                SeasonTimeSchemaVerifier.class.getResourceAsStream("/db/season-time/" + SCRIPT)) {
            require(in != null);
            byte[] bytes = in.readAllBytes();
            require(SHA.equals(MembershipMigrationManifest.sha(bytes)));
            String sql = new String(bytes, StandardCharsets.UTF_8);
            require(!sql.contains("\r") && !sql.startsWith("\uFEFF") && sql.endsWith("\n"));
            return bytes;
        } catch (Exception invalid) {
            throw new IllegalStateException("V14_SOURCE_IDENTITY_REQUIRED", invalid);
        }
    }

    static void extend(TournamentResultSchemaModel model) {
        String sql = new String(source(), StandardCharsets.UTF_8);
        var replacements =
                Pattern.compile(
                                "(?s)CREATE TRIGGER (\\w+) BEFORE (INSERT|UPDATE) ON (\\w+) FOR EACH ROW(?: PRECEDES tr_start_tournament_status)?\\s*(.*?)\\$\\$")
                        .matcher(sql);
        int count = 0;
        while (replacements.find()) {
            String name = replacements.group(1);
            require(Set.of("tr_v2_binding_insert", "tr_v2_tournament_period").contains(name));
            var old = model.model.triggers.stream().filter(t -> t.name().equals(name)).toList();
            require(old.size() == 1);
            var tr = old.getFirst();
            require(
                    tr.table().equals(replacements.group(3))
                            && tr.event().equals(replacements.group(2)));
            model.model.triggers.set(
                    model.model.triggers.indexOf(tr),
                    new WorkflowSchemaModel.Trigger(
                            name,
                            tr.table(),
                            tr.event(),
                            replacements.group(4).strip(),
                            tr.order()));
            count++;
        }
        require(count == 2);
    }

    static void history(
            Map<String, byte[]> eleven,
            byte[] twelve,
            List<SeasonRegistrationCandidate.Applied> facts) {
        require(facts.size() == 14);
        RankTerminalSchemaVerifier.history(eleven, twelve, facts.subList(0, 13));
        var last = facts.getLast();
        require(
                last.rank() == 14
                        && "14".equals(last.version())
                        && SCRIPT.equals(last.script())
                        && last.success()
                        && "SQL".equals(last.type())
                        && last.checksum()
                                == MembershipMigrationManifest.checksum(
                                        SCRIPT, new String(source(), StandardCharsets.UTF_8)));
    }
}
