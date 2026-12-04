package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;

public final class SeasonRegistrationCandidate {
    public static final String V8 = "V8__season_enrollment_workflow.sql";
    public static final String V9 = "V9__registration_approval_workflow.sql";
    public static final String V8_SHA =
            "b2121ac10b673d9b01f411c08c1d02b5a07673df78d12edd5f7c80752fc402d2";
    public static final String V9_SHA =
            "aa08a7e790ea90dd7f734f33d5aa27491dde16674ea7961733e765929700a051";

    private SeasonRegistrationCandidate() {}

    public record Applied(
            int rank, String version, String script, int checksum, boolean success, String type) {}

    public static SortedMap<String, String> inventory(Map<String, byte[]> supplied) {
        if (supplied == null || supplied.size() != 9) throw rejected();
        var baseline = SeasonCompatibilityCandidate.baseline();
        var names = new HashSet<>(baseline.keySet());
        names.add(V8);
        names.add(V9);
        if (!supplied.keySet().equals(names)) throw rejected();
        var result = new TreeMap<String, String>();
        for (var entry : baseline.entrySet()) {
            String actual = new String(supplied.get(entry.getKey()), StandardCharsets.UTF_8);
            boolean normalize =
                    Set.of(RuntimeMigrationManifest.SCRIPT, TournamentLocationCandidate.SCRIPT)
                            .contains(entry.getKey());
            if (!(normalize
                    ? actual.replace("\r\n", "\n").equals(entry.getValue().replace("\r\n", "\n"))
                    : actual.equals(entry.getValue()))) throw rejected();
            result.put(entry.getKey(), actual);
        }
        result.put(V8, candidate(supplied.get(V8), V8_SHA));
        result.put(V9, candidate(supplied.get(V9), V9_SHA));
        if (!tables(result.get(V8))
                        .equals(
                                List.of(
                                        "rank_seasons",
                                        "user_season_enrollments",
                                        "rank_season_lifecycle_audits",
                                        "season_workflow_commands"))
                || !tables(result.get(V9))
                        .equals(
                                List.of(
                                        "tournament_season_bindings",
                                        "tournament_registration_requests",
                                        "tournament_registration_nominations",
                                        "tournament_approved_rosters",
                                        "tournament_approved_players",
                                        "registration_workflow_commands",
                                        "tournament_registration_closures",
                                        "tournament_official_entries",
                                        "tournament_materialization_receipts"))) throw rejected();
        WorkflowTriggerInventory.verify(result.get(V8), result.get(V9));
        return Collections.unmodifiableSortedMap(result);
    }

    private static String candidate(byte[] bytes, String sha) {
        if (bytes == null) throw rejected();
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF") || text.indexOf('\r') >= 0 || !text.endsWith("\n"))
            throw rejected();
        try {
            if (!MembershipMigrationManifest.sha(bytes).equals(sha)) throw rejected();
        } catch (Exception failure) {
            throw rejected();
        }

        var delimiters = Pattern.compile("(?m)^DELIMITER (.+)$").matcher(text);
        boolean body = false;
        while (delimiters.find()) {
            String delimiter = delimiters.group(1);
            if (delimiter.equals("$$") && !body) body = true;
            else if (delimiter.equals(";") && body) body = false;
            else throw rejected();
        }
        if (body) throw rejected();
        return text;
    }

    public static List<String> tables(String sql) {
        return Pattern.compile("(?m)^CREATE TABLE (\\w+) ")
                .matcher(sql)
                .results()
                .map(m -> m.group(1))
                .toList();
    }

    public static int history(Map<String, byte[]> supplied, List<Applied> history) {
        var sources = inventory(supplied);
        if (history == null || !Set.of(7, 9).contains(history.size())) throw rejected();
        int i = 0;
        for (var entry : sources.entrySet()) {
            if (i == history.size()) break;
            var row = history.get(i++);
            if (row.rank() != i
                    || !Integer.toString(i).equals(row.version())
                    || !entry.getKey().equals(row.script())
                    || !row.success()
                    || !"SQL".equals(row.type())
                    || row.checksum()
                            != MembershipMigrationManifest.checksum(
                                    entry.getKey(), entry.getValue())) throw rejected();
        }
        return history.size();
    }

    public static List<Class<?>> additionalTypes() {
        return List.of(
                com.sporthubrank.persistence.TeamMembershipEntity.class,
                com.sporthubrank.persistence.TeamMembershipAuditEntity.class,
                com.sporthubrank.persistence.RankSeasonEntity.class,
                com.sporthubrank.persistence.UserSeasonEnrollmentEntity.class,
                com.sporthubrank.persistence.RankSeasonLifecycleAuditEntity.class,
                com.sporthubrank.workflow.WorkflowBindingEntity.class,
                com.sporthubrank.workflow.WorkflowRegistrationEntity.class,
                com.sporthubrank.workflow.WorkflowNominationEntity.class,
                com.sporthubrank.workflow.WorkflowFrozenRosterEntity.class,
                com.sporthubrank.workflow.WorkflowFrozenPlayerEntity.class,
                com.sporthubrank.workflow.WorkflowRegistrationCommandEntity.class,
                com.sporthubrank.workflow.WorkflowOfficialEntryEntity.class);
    }

    public static PersistenceManagedTypes managedTypes(PersistenceManagedTypes base) {
        var names = new LinkedHashSet<>(base.getManagedClassNames());
        if (names.size() != base.getManagedClassNames().size()) throw rejected();
        var allowed = additionalTypes().stream().map(Class::getName).toList();
        for (String name : names)
            if (!name.startsWith("com.sporthub.") && !allowed.contains(name)) throw rejected();
        names.addAll(allowed);
        return PersistenceManagedTypes.of(new ArrayList<>(names), base.getManagedPackages());
    }

    private static IllegalStateException rejected() {
        return new IllegalStateException("WORKFLOW_V2_LINEAGE_REJECTED");
    }
}
