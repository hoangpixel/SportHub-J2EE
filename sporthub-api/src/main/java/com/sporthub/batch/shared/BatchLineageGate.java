package com.sporthub.batch.shared;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "sporthub.batch.enabled", havingValue = "true")
public final class BatchLineageGate implements InitializingBean {
    private final org.springframework.core.env.Environment env;
    private final javax.sql.DataSource ds;
    private final org.springframework.orm.jpa.JpaTransactionManager tx;
    private final jakarta.persistence.EntityManagerFactory factory;

    public BatchLineageGate(
            org.springframework.core.env.Environment env,
            javax.sql.DataSource ds,
            org.springframework.transaction.PlatformTransactionManager manager,
            jakarta.persistence.EntityManagerFactory factory) {
        if (!(manager instanceof org.springframework.orm.jpa.JpaTransactionManager jpa)
                || jpa.getDataSource() != ds
                || jpa.getEntityManagerFactory() != factory)
            throw new IllegalStateException("BATCH_SHARED_JPA_UNIT_REQUIRED");
        this.env = env;
        this.ds = ds;
        this.tx = jpa;
        this.factory = factory;
    }

    public void requireReady() {
        com.sporthub.config.BatchSchemaVerifier.verifyInstalled(env, ds);
    }

    @Override
    public void afterPropertiesSet() {
        requireReady();
    }
}
