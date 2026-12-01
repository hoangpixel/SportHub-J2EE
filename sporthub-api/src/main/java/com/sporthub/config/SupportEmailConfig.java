package com.sporthub.config;

import com.sporthub.service.supportmail.SupportEmailDeduplicator;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.Executor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class SupportEmailConfig {
  @Bean("supportEmailExecutor")
  public Executor supportEmailExecutor() {
    // Same bounded-executor mechanism as OTP, separate capacity so support cannot starve it.
    var executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(1);
    executor.setMaxPoolSize(2);
    executor.setQueueCapacity(100);
    executor.setThreadNamePrefix("support-email-");
    executor.setWaitForTasksToCompleteOnShutdown(false);
    return executor;
  }

  @Bean
  public SupportEmailDeduplicator supportEmailDeduplicator(ObjectProvider<Clock> clocks) {
    return new SupportEmailDeduplicator(clocks.getIfAvailable(Clock::systemUTC), 10_000,
        Duration.ofHours(24));
  }
}
