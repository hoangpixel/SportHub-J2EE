package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;

public final class TournamentImageMigration {
    static final String SCRIPT = "V22__tournament_images.sql";
    static final String TABLE = "tournament_images";

    static byte[] source() {
        try (var in =
                TournamentImageMigration.class.getResourceAsStream(
                        "/db/venue-operations/" + SCRIPT)) {
            if (in == null) throw new IllegalStateException();
            var b = in.readAllBytes();
            if (!"1ed4a9a120e70d4da571d95a57bccf90eca6c8d4bd7170bc386ce5cd2ee35ef4"
                    .equals(MembershipMigrationManifest.sha(b))) throw new IllegalStateException();
            return b;
        } catch (Exception e) {
            throw new IllegalStateException("V22_SOURCE_IDENTITY_REQUIRED", e);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied r) {
        if (r.rank() != 22
                || !"22".equals(r.version())
                || !SCRIPT.equals(r.script())
                || !r.success()
                || !"SQL".equals(r.type())
                || r.checksum()
                        != MembershipMigrationManifest.checksum(
                                SCRIPT, new String(source(), StandardCharsets.UTF_8)))
            throw new IllegalStateException("V22_HISTORY_CHANGED");
    }

    public static void verify(JdbcTemplate jdbc) {
        var history = DevelopmentAutoMigration.history(jdbc);
        if (history.size() < 22 || history.size() > BookingRefundRequestMigration.CURRENT_VERSION)
            throw new IllegalStateException("V22_REQUIRED");
        last(history.get(21));
        if (history.size() >= 23) VenueBatchMigration.last(history.get(22));
        if (history.size() >= 24)
            BookingRefundRequestMigration.history(
                    RuntimeMigrationSelection.sources(),
                    RuntimeMigrationSelection.repositorySources()
                            .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                    history);
        var columns = jdbc.queryForList(VenueOperationsSchemaVerifier.COLUMNS, String.class);
        for (String c :
                java.util.List.of(
                        "tournament_images.tournament_id bigint NO - -",
                        "tournament_images.image_url varchar(1000) YES - -",
                        "tournament_images.version bigint NO - -",
                        "tournament_images.updated_by bigint NO - -",
                        "tournament_images.updated_at datetime(6) NO - -"))
            if (!columns.contains(c)) throw new IllegalStateException("V22_METADATA_CHANGED:" + c);
        if (!jdbc.queryForList(VenueOperationsSchemaVerifier.INDEXES, String.class)
                .contains("tournament_images primary tournament_id"))
            throw new IllegalStateException("V22_KEY_REQUIRED");
        var keys = jdbc.queryForList(VenueOperationsSchemaVerifier.FOREIGN_KEYS, String.class);
        for (String fk :
                java.util.List.of(
                        "tournament_images.tournament_id tournaments.id",
                        "tournament_images.updated_by users.id"))
            if (!keys.contains(fk)) throw new IllegalStateException("V22_FOREIGN_KEY_REQUIRED");
    }
}
