package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.sporthub.config.WorkflowSchemaModel.require;

final class VenueBatchMigration {
    static final String SCRIPT = "V23__shared_spring_batch.sql";

    static byte[] source() {
        try (var in =
                VenueBatchMigration.class.getResourceAsStream("/db/venue-operations/" + SCRIPT)) {
            require(in != null);
            var bytes = in.readAllBytes();
            require(Arrays.equals(bytes, BatchSchemaVerifier.source()));
            return bytes;
        } catch (Exception invalid) {
            throw new IllegalStateException("V23_SOURCE_IDENTITY_REQUIRED", invalid);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied row) {
        require(
                row.rank() == 23
                        && "23".equals(row.version())
                        && SCRIPT.equals(row.script())
                        && row.success()
                        && "SQL".equals(row.type())
                        && row.checksum()
                                == MembershipMigrationManifest.checksum(
                                        SCRIPT, new String(source(), StandardCharsets.UTF_8)));
    }

    static void history(
            Map<String, byte[]> eleven,
            byte[] twelve,
            List<SeasonRegistrationCandidate.Applied> facts) {
        require(facts.size() == 23);
        VenueMigration.history(eleven, twelve, facts.subList(0, 22));
        last(facts.getLast());
    }
}
