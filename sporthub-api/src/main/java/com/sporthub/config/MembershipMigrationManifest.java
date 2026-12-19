package com.sporthub.config;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.ResourceProvider;
import org.flywaydb.core.api.resource.LoadableResource;
import org.flywaydb.core.internal.resolver.ChecksumCalculator;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import javax.sql.DataSource;

public final class MembershipMigrationManifest {
    public static final String SHA256 =
            "03f858bf51add8f645370f9442f5e60150b4df230fa80191d7fa08734813b1e4";
    public static final String SCRIPT = "V5__team_membership.sql";
    private static final Map<String, String> CORE =
            Map.of(
                    "V1__core_schema.sql",
                            "4fab3c5795909fde576d00e75f5d48a3807cf56daa69ae91b5c3d75714eb63b0",
                    "V2__password_reset.sql",
                            "055d560069d87927fd0b9be650e6f4d5d1fa7b33a131aa01007443361a6353a5",
                    "V3__venue_court_schedule.sql",
                            "5ff33244dc2799703dd01dff44e4f676b06f90fabba6bd7b8d606e81d69f4d4e",
                    "V4__court_reservations.sql",
                            "502754de8c7fa45eb5bac3af539dc799ed3a293bd478681f31a1aa8bb62ee6fc");

    private MembershipMigrationManifest() {}

    public static SortedMap<String, String> load(Environment env) {
        try {
            var result = new TreeMap<String, String>();
            for (var entry : CORE.entrySet())
                try (var in =
                        new ClassPathResource("db/migration/" + entry.getKey()).getInputStream()) {
                    byte[] bytes = in.readAllBytes();
                    require(sha(bytes).equals(entry.getValue()));
                    result.put(entry.getKey(), new String(bytes, StandardCharsets.UTF_8));
                }
            byte[] sql;
            try (var in = new ClassPathResource("db/migration/" + SCRIPT).getInputStream()) {
                sql = in.readAllBytes();
            }
            require(sha(sql).equals(SHA256));
            if (env.containsProperty("sporthub.team.membership.migration-file")) {
                var file =
                        Path.of(
                                        Objects.requireNonNull(
                                                env.getProperty(
                                                        "sporthub.team.membership.migration-file")))
                                .toAbsolutePath();
                require(Files.isRegularFile(file) && sha(Files.readAllBytes(file)).equals(SHA256));
            }
            result.put(SCRIPT, new String(sql, StandardCharsets.UTF_8));
            return result;
        } catch (Exception failure) {
            throw new IllegalStateException("Membership migration source manifest rejected");
        }
    }

    static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    public static LoadableResource resource(String name, String sql) {
        return new LoadableResource() {
            public Reader read() {
                return new StringReader(sql);
            }

            public String getAbsolutePath() {
                return "membership-reviewed/" + name;
            }

            public String getAbsolutePathOnDisk() {
                return null;
            }

            public String getFilename() {
                return name;
            }

            public String getRelativePath() {
                return name;
            }
        };
    }

    public static int checksum(String name, String sql) {
        return ChecksumCalculator.calculate(resource(name, sql));
    }

    public static void validate(DataSource ds, SortedMap<String, String> sources) {
        var resources = new TreeMap<String, LoadableResource>();
        sources.forEach((name, sql) -> resources.put(name, resource(name, sql)));
        var provider =
                new ResourceProvider() {
                    public LoadableResource getResource(String name) {
                        return resources.get(name);
                    }

                    public Collection<LoadableResource> getResources(
                            String prefix, String[] suffixes) {
                        return resources.values().stream()
                                .filter(
                                        r ->
                                                r.getFilename().startsWith(prefix)
                                                        && Arrays.stream(suffixes)
                                                                .anyMatch(
                                                                        r.getFilename()::endsWith))
                                .toList();
                    }
                };
        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:membership-manifest-only")
                .resourceProvider(provider)
                .javaMigrationClassProvider(() -> List.of())
                .callbacks(new org.flywaydb.core.api.callback.Callback[0])
                .skipDefaultCallbacks(true)
                .cleanDisabled(true)
                .baselineOnMigrate(false)
                .createSchemas(false)
                .outOfOrder(false)
                .placeholderReplacement(false)
                .validateMigrationNaming(true)
                .target(Integer.toString(sources.size()))
                .load()
                .validate();
    }

    private static void require(boolean condition) {
        if (!condition) throw new IllegalStateException("Invalid manifest");
    }
}
