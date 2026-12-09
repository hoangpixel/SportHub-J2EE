package com.sporthub.config;

import static com.sporthub.config.WorkflowSchemaModel.require;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.core.env.Environment;

public final class SupportVisibilityMigration {
    static final int VERSION = 30;
    static final String TABLE = "support_conversation_visibility";
    static final String SCRIPT = "V30__support_conversation_visibility.sql";
    static final Set<String> DEFAULT_FOREIGN_KEYS =
            Set.of("fk_support_visibility_conversation", "fk_support_visibility_user");
    private static final String SHA =
            "dd82a9ee57b0e5f6ad45ef1d382ed6055f0c963108b26c35995c54c963c4099a";

    static byte[] source() {
        try (var input = SupportVisibilityMigration.class.getResourceAsStream("/db/support/" + SCRIPT)) {
            require(input != null);
            var bytes = input.readAllBytes();
            require(SHA.equals(MembershipMigrationManifest.sha(bytes)));
            return bytes;
        } catch (Exception failure) {
            throw new IllegalStateException("SUPPORT_VISIBILITY_SOURCE_IDENTITY_REQUIRED", failure);
        }
    }

    static List<SeasonRegistrationCandidate.Applied> verifyTail(
            List<SeasonRegistrationCandidate.Applied> rows) {
        require(rows.size() <= VERSION);
        if (rows.size() < VERSION) return rows;
        var row = rows.getLast();
        require(row.rank() == VERSION && "30".equals(row.version()) && SCRIPT.equals(row.script())
                && row.success() && "SQL".equals(row.type())
                && row.checksum() == MembershipMigrationManifest.checksum(
                        SCRIPT, new String(source(), StandardCharsets.UTF_8)));
        return rows.subList(0, VERSION - 1);
    }

    static void history(Map<String, byte[]> eleven, byte[] twelve,
            List<SeasonRegistrationCandidate.Applied> rows) {
        BookingRefundRequestMigration.history(eleven, twelve, verifyTail(rows));
    }

    static void extend(TournamentResultSchemaModel expected) {
        require(expected.model.tables.putIfAbsent(TABLE, shape()) == null);
    }

    static WorkflowSchemaModel.Table shape() {
        // Normalize the pinned MySQL KEY alias and implicit NO ACTION (equivalent to RESTRICT).
        var sql = new String(source(), StandardCharsets.UTF_8)
                .replace("KEY idx_support_visibility_inbox", "INDEX idx_support_visibility_inbox")
                .replaceAll("REFERENCES (support_conversations|users) \\(id\\)",
                        "REFERENCES $1(id) ON UPDATE RESTRICT ON DELETE RESTRICT");
        var model = WorkflowSchemaModel.extension(new TreeMap<>(), sql);
        require(model.tables.keySet().equals(Set.of(TABLE)));
        var table = model.tables.get(TABLE);
        require(table.fks.keySet().equals(DEFAULT_FOREIGN_KEYS));
        table.tableCollation = "utf8mb4_unicode_ci";
        return table;
    }

    public static boolean available(Environment env) {
        return CloudRuntime.active(env)
                || DevelopmentV13Bootstrap.venue(env) && BatchSchemaVerifier.enabled(env)
                || env.getProperty("spring.datasource.url", "").startsWith("jdbc:h2:mem:")
                        && env.getProperty("sporthub.test.support-visibility", Boolean.class, false);
    }
}
