package com.sporthub.config;

import org.springframework.core.env.Environment;

/** Reserved explicit opt-in. Acceptance has NOT authorized an executable rollout or writer composition. */
public final class V12RolloutPreparation {
    public static final String OPERATION="sporthub.workflow.migrations.v12.operation";
    public static final String UPGRADE="UPGRADE_VERIFIED_V11_TO_V12";
    private V12RolloutPreparation(){}
    public static void beforeSelection(Environment env){
        String operation=env.getProperty(OPERATION);
        if(LocalV12StartupTest.enabled(env)&&operation!=null)throw new IllegalStateException("V12_STARTUP_TEST_CONFLICTS_WITH_PRODUCTION_ROLLOUT");
        if(operation==null)return;
        if(!UPGRADE.equals(operation))throw new IllegalStateException("V12_EXPLICIT_OPERATION_INVALID");
        // Deliberately unconditional: flags, hashes or a name cannot stand in for MySQL acceptance.
        throw new IllegalStateException("V12_ACCEPTANCE_PENDING_EXECUTABLE_ROLLOUT_DISABLED");
    }
}
