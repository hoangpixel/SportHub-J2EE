package com.sporthub.config;

import com.sporthubrank.persistence.JpaTeamMembershipWriter;
import com.sporthubrank.persistence.JpaTeamMembershipWriter.Command;
import com.sporthubrank.persistence.JpaTeamMembershipWriter.Receipt;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Lazy HTTP delegation only; no transaction, alternative writer or independent approval. */
@Component
public final class TeamMembershipHttpRuntime {
    private final Environment environment;
    private final ObjectProvider<JpaTeamMembershipWriter> writers;
    private final ObjectProvider<TeamMembershipRuntimePrerequisites> readiness;

    public TeamMembershipHttpRuntime(Environment environment, ObjectProvider<JpaTeamMembershipWriter> writers) {
        this(environment,writers,null);
    }
    @org.springframework.beans.factory.annotation.Autowired
    public TeamMembershipHttpRuntime(Environment environment,ObjectProvider<JpaTeamMembershipWriter> writers,
            ObjectProvider<TeamMembershipRuntimePrerequisites> readiness){
        this.environment=environment;this.writers=writers;this.readiness=readiness;
    }

    public void requireReady() {
        if (!"true".equals(environment.getProperty("sporthub.team.membership.enabled"))) throw unavailable();
        try {
            TeamMembershipRuntimePrerequisites.verify(environment);
            if(readiness==null||readiness.getIfAvailable()==null)throw unavailable();
        } catch (IllegalStateException notReady) {
            throw unavailable(); // Do not expose prerequisite internals or resolve the writer.
        }
    }

    public Receipt execute(Command command) {
        requireReady();
        var writer = writers.getIfAvailable();
        if (writer == null) throw unavailable();
        return writer.execute(command); // Existing runner commits before this call returns.
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "MEMBERSHIP_RUNTIME_NOT_READY");
    }
}
