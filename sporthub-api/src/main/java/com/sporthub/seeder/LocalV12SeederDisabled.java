package com.sporthub.seeder;

public final class LocalV12SeederDisabled
        implements org.springframework.context.annotation.Condition {
    public boolean matches(
            org.springframework.context.annotation.ConditionContext context,
            org.springframework.core.type.AnnotatedTypeMetadata metadata) {
        return com.sporthub.config.RankDemoMode.enabled(context.getEnvironment())
                        && !com.sporthub.config.RankDemoMode.install(context.getEnvironment())
                || !com.sporthub.config.LocalV12Application.enabled(context.getEnvironment());
    }
}
