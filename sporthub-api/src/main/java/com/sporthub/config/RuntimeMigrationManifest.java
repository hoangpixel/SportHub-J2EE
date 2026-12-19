package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;

public final class RuntimeMigrationManifest {
    public static final String SCRIPT = "V6__tournament_management.sql";
    public static final String SHA256 =
            "3b94396caea4823d37d5123ba1623195bf7b98a381253c9815554c9f8961d06d";

    public static String tournamentLocationReviewCandidate() {
        return TournamentLocationCandidate.source();
    }

    private RuntimeMigrationManifest() {}

    public static SortedMap<String, String> load(Environment env) {
        var result = MembershipMigrationManifest.load(env);
        try (var in = new ClassPathResource("db/migration/" + SCRIPT).getInputStream()) {
            byte[] bytes = in.readAllBytes();
            if (!sourceSha(new String(bytes, StandardCharsets.UTF_8)).equals(SHA256))
                throw new IllegalStateException();
            result.put(SCRIPT, new String(bytes, StandardCharsets.UTF_8));
            return result;
        } catch (Exception failure) {
            throw new IllegalStateException("Tournament V6 source manifest rejected");
        }
    }

    public static SortedMap<String, String> all(Environment env) {
        var result = load(env);
        result.put(TournamentLocationCandidate.SCRIPT, TournamentLocationCandidate.source());
        return result;
    }

    public static SortedMap<String, String> through(Environment env, int version) {
        if (version != 6 && version != 7)
            throw new IllegalStateException("Unsupported Tournament migration scope");
        return version == 7 ? all(env) : load(env);
    }

    public static SortedMap<String, String> installed(Environment env, javax.sql.DataSource ds) {
        Integer count =
                new org.springframework.jdbc.core.JdbcTemplate(ds)
                        .queryForObject(
                                "SELECT COUNT(*) FROM flyway_schema_history", Integer.class);
        return through(env, count == null ? 0 : count);
    }

    static void requireSources(SortedMap<String, String> sources) {
        var six = new TreeMap<>(sources);
        six.remove(TournamentLocationCandidate.SCRIPT);
        requireV6Source(six);
        if (sources.size() == 6) return;
        try {
            if (sources.size() != 7
                    || !TournamentLocationCandidate.SHA256.equals(
                            sourceSha(sources.get(TournamentLocationCandidate.SCRIPT))))
                throw new IllegalStateException();
        } catch (Exception invalid) {
            throw new IllegalStateException("Exact pinned V1-V7 source manifest required");
        }
    }

    static String sourceSha(String sql) throws Exception {
        return MembershipMigrationManifest.sha(
                sql.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
    }

    static void requireV6Source(SortedMap<String, String> sources) {
        try {
            if (!sources.entrySet()
                            .containsAll(
                                    MembershipMigrationManifest.load(
                                                    new org.springframework.core.env
                                                            .StandardEnvironment())
                                            .entrySet())
                    || sources.size() != 6
                    || !SHA256.equals(sourceSha(sources.get(SCRIPT))))
                throw new IllegalStateException();
        } catch (Exception invalid) {
            throw new IllegalStateException("Exact pinned V1-V6 source manifest required");
        }
    }
}
