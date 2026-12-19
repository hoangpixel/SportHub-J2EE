package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.core.env.AbstractEnvironment;

public final class SeasonCompatibilityCandidate {
    public static final String SCRIPT = "V8__season_compatibility.sql";
    public static final String SHA256 =
            "5bde015e2ddd8e6bbf6f91d7c88c92e5941d56469cc1388333df2f786773d7df";

    public record Column(String type, boolean nullable, boolean generated) {}

    public record Applied(
            int installedRank,
            String version,
            String script,
            int checksum,
            boolean success,
            String type) {}

    public enum History {
        REVIEWED_V7,
        REVIEWED_V8
    }

    private SeasonCompatibilityCandidate() {}

    public static Map<String, Column> schema(byte[] bytes) {
        require(bytes != null && bytes.length > 0, "V8_SOURCE_REQUIRED");
        String sql = new String(bytes, StandardCharsets.UTF_8);
        require(
                !sql.startsWith("\uFEFF") && sql.indexOf('\r') < 0 && sql.endsWith("\n"),
                "V8_CANONICAL_LF_REQUIRED");
        try {
            require(
                    SHA256.equals(MembershipMigrationManifest.sha(bytes)),
                    "V8_SOURCE_SHA256_MISMATCH");
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA256_UNAVAILABLE");
        } catch (RuntimeException rejected) {
            throw rejected;
        } catch (Exception rejected) {
            throw new IllegalStateException("V8_SOURCE_REJECTED");
        }
        var columns = new LinkedHashMap<String, Column>();
        var matcher =
                Pattern.compile(
                                "(?m)^    ([a-z_]+) (BIGINT|INT|VARCHAR\\(\\d+\\)|DATETIME\\(6\\)|DECIMAL\\(3,2\\))([^\\n]*)$")
                        .matcher(sql);
        while (matcher.find()) {
            String tail = matcher.group(3);
            require(
                    columns.put(
                                    matcher.group(1),
                                    new Column(
                                            matcher.group(2),
                                            !tail.contains("NOT NULL"),
                                            tail.contains("GENERATED ALWAYS")))
                            == null,
                    "V8_DUPLICATE_COLUMN");
        }
        require(
                columns.size() == 16 && columns.get("occupied_sport_id").generated(),
                "V8_MAPPING_SHAPE_REJECTED");
        return Collections.unmodifiableMap(columns);
    }

    public static SortedMap<String, String> baseline() {
        return Collections.unmodifiableSortedMap(
                RuntimeMigrationManifest.all(new AbstractEnvironment() {}));
    }

    public static SortedMap<String, String> inventory(Map<String, byte[]> supplied) {
        require(supplied != null && supplied.size() == 8, "V8_EXACT_INVENTORY_REQUIRED");
        var expected = baseline();
        var names = new HashSet<>(expected.keySet());
        names.add(SCRIPT);
        require(supplied.keySet().equals(names), "V8_EXACT_INVENTORY_REQUIRED");
        var result = new TreeMap<String, String>();
        for (var entry : expected.entrySet()) {
            byte[] bytes = supplied.get(entry.getKey());
            require(bytes != null, "V8_BASELINE_SOURCE_REQUIRED");
            String actual = new String(bytes, StandardCharsets.UTF_8), reviewed = entry.getValue();
            boolean normalized =
                    entry.getKey().equals(RuntimeMigrationManifest.SCRIPT)
                            || entry.getKey().equals(TournamentLocationCandidate.SCRIPT);
            require(
                    (normalized
                            ? actual.replace("\r\n", "\n").equals(reviewed.replace("\r\n", "\n"))
                            : actual.equals(reviewed)),
                    "V8_BASELINE_DRIFT");
            result.put(entry.getKey(), actual);
        }
        byte[] candidate = supplied.get(SCRIPT);
        schema(candidate);
        result.put(SCRIPT, new String(candidate, StandardCharsets.UTF_8));
        return Collections.unmodifiableSortedMap(result);
    }

    public static org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes managedTypes(
            org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes base) {
        Objects.requireNonNull(base);
        var names = new LinkedHashSet<>(base.getManagedClassNames());
        require(names.size() == base.getManagedClassNames().size(), "V8_DUPLICATE_MANAGED_TYPE");
        for (String name : names)
            require(
                    name.startsWith("com.sporthub.")
                            || name.equals("com.sporthubrank.persistence.TeamMembershipEntity")
                            || name.equals(
                                    "com.sporthubrank.persistence.TeamMembershipAuditEntity"),
                    "V8_BROAD_SEASON_SCAN_REJECTED");
        names.add("com.sporthubrank.persistence.TeamMembershipEntity");
        names.add("com.sporthubrank.persistence.TeamMembershipAuditEntity");
        names.add("com.sporthubrank.persistence.RankSeasonEntity");
        return org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes.of(
                new ArrayList<>(names), base.getManagedPackages());
    }

    public static void inspectUnit(
            jakarta.persistence.EntityManager em,
            org.springframework.transaction.PlatformTransactionManager manager,
            javax.sql.DataSource datasource) {
        require(
                em != null
                        && datasource != null
                        && manager instanceof org.springframework.orm.jpa.JpaTransactionManager,
                "V8_SINGLE_UNIT_REQUIRED");
        var tx = (org.springframework.orm.jpa.JpaTransactionManager) manager;
        require(
                tx.getEntityManagerFactory() == em.getEntityManagerFactory()
                        && tx.getDataSource() == datasource,
                "V8_SINGLE_UNIT_REQUIRED");
        require(
                "UTC"
                        .equals(
                                String.valueOf(
                                        em.getEntityManagerFactory()
                                                .getProperties()
                                                .get("hibernate.jdbc.time_zone"))),
                "V8_UTC_REQUIRED");
        for (var type :
                List.of(
                        com.sporthub.entity.User.class,
                        com.sporthub.entity.Sport.class,
                        com.sporthub.entity.UserSportRank.class,
                        com.sporthubrank.persistence.TeamMembershipEntity.class,
                        com.sporthubrank.persistence.TeamMembershipAuditEntity.class,
                        com.sporthubrank.persistence.RankSeasonEntity.class))
            em.getMetamodel().entity(type);
    }

    public static History history(Map<String, byte[]> supplied, List<Applied> history) {
        var sources = inventory(supplied);
        require(
                history != null && (history.size() == 7 || history.size() == 8),
                "V8_HISTORY_SCOPE_REJECTED");
        int index = 0;
        for (var entry : sources.entrySet()) {
            if (index == history.size()) break;
            var row = history.get(index++);
            require(
                    row != null
                            && row.installedRank() == index
                            && Integer.toString(index).equals(row.version())
                            && entry.getKey().equals(row.script())
                            && row.success()
                            && "SQL".equals(row.type())
                            && row.checksum()
                                    == MembershipMigrationManifest.checksum(
                                            entry.getKey(), entry.getValue()),
                    "V8_HISTORY_REJECTED");
        }
        return history.size() == 7 ? History.REVIEWED_V7 : History.REVIEWED_V8;
    }

    private static void require(boolean condition, String code) {
        if (!condition) throw new IllegalStateException(code);
    }
}
