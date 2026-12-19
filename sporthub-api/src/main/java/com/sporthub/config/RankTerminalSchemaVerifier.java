package com.sporthub.config;

import java.util.*;
import java.util.function.Function;
import java.nio.charset.StandardCharsets;
import org.springframework.core.env.Environment;
import static com.sporthub.config.WorkflowSchemaModel.require;

public final class RankTerminalSchemaVerifier {
    public static final String SCRIPT = "V13__rank_season_terminal_workflow.sql";
    public static final String SHA =
            "ec7f01083928d562e19cb2694bfdac88531cb789bd7605350fb685be849fceb2";
    public static final String ENABLED = "sporthub.development.rank-demo-terminal";

    private RankTerminalSchemaVerifier() {}

    public static boolean enabled(Environment env) {
        boolean value = env.getProperty(ENABLED, Boolean.class, false);
        if (value) require(CloudRuntime.team(env) || RankDemoMode.enabled(env));
        return value;
    }

    public static byte[] source() {
        try (var in =
                RankTerminalSchemaVerifier.class.getResourceAsStream(
                        "/db/rank-terminal/" + SCRIPT)) {
            require(in != null);
            byte[] bytes = in.readAllBytes();
            require(SHA.equals(MembershipMigrationManifest.sha(bytes)));
            String sql = new String(bytes, StandardCharsets.UTF_8);
            require(!sql.contains("\r") && !sql.startsWith("\uFEFF") && sql.endsWith("\n"));
            return bytes;
        } catch (Exception invalid) {
            throw new IllegalStateException("V13_SOURCE_IDENTITY_REQUIRED", invalid);
        }
    }

    static WorkflowSchemaModel extend(TournamentResultSchemaModel expected, String sql) {
        String adapted = sql.replaceAll("(?im)^ALTER TABLE \\w+ DROP CHECK \\w+;", "");
        var extra = WorkflowSchemaModel.extension(new TreeMap<>(), adapted);
        for (var entry : extra.tables.entrySet()) {
            var old = expected.model.tables.get(entry.getKey());
            if (old == null) {
                expected.model.tables.put(entry.getKey(), entry.getValue());
                continue;
            }
            require(
                    !entry.getValue().exact
                            && entry.getValue().columns.isEmpty()
                            && entry.getValue().keys.isEmpty()
                            && entry.getValue().fks.isEmpty());
            for (var check : entry.getValue().checks.entrySet())
                require(old.checks.replace(check.getKey(), check.getValue()) != null);
        }
        expected.model.triggers.addAll(extra.triggers);
        return extra;
    }

    static void history(
            Map<String, byte[]> eleven,
            byte[] twelve,
            List<SeasonRegistrationCandidate.Applied> facts) {
        require(facts.size() == 13);
        TournamentUnrankedSchemaVerifier.history(eleven, twelve, facts.subList(0, 12));
        var last = facts.getLast();
        String sql = new String(source(), StandardCharsets.UTF_8);
        require(
                last.rank() == 13
                        && "13".equals(last.version())
                        && SCRIPT.equals(last.script())
                        && last.success()
                        && "SQL".equals(last.type())
                        && last.checksum() == MembershipMigrationManifest.checksum(SCRIPT, sql));
    }

    public static void verifySelected(
            Environment env,
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> eleven,
            byte[] twelve,
            TournamentResultSchemaVerifier.Target target) {
        if (CloudRuntime.active(env)) {
            CloudRuntime.verifySchema(env, query, target);
            return;
        }
        TournamentUnrankedSchemaVerifier.verifyForward(
                query,
                eleven,
                twelve,
                target,
                enabled(env) ? new String(source(), StandardCharsets.UTF_8) : null,
                DevelopmentV13Bootstrap.enabled(env),
                DevelopmentV13Bootstrap.venue(env),
                BatchSchemaVerifier.enabled(env));
    }
}
