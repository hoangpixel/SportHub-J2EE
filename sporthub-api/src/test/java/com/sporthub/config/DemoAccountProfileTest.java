package com.sporthub.config;
import com.sporthub.seeder.DemoAccountSeeder;
import com.sporthub.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DemoAccountProfileTest {
  ApplicationContextRunner context(String profile) {
    return new ApplicationContextRunner().withUserConfiguration(DemoAccountSeeder.class)
      .withPropertyValues("spring.profiles.active="+profile)
      .withBean(FreshE2eGuard.class,()->mock(FreshE2eGuard.class))
      .withBean(UserRepository.class,()->mock(UserRepository.class))
      .withBean(RoleRepository.class,()->mock(RoleRepository.class))
      .withBean(UserRoleRepository.class,()->mock(UserRoleRepository.class))
      .withBean(PasswordEncoder.class,()->mock(PasswordEncoder.class));
  }
  @Test void demoOffByDefault() {
    context("dev").run(c->{assertNull(c.getStartupFailure());assertFalse(c.containsBean("demoAccountSeeder"));});
  }
  @Test void enabledOnlyInDev() {
    context("dev").withPropertyValues("app.demo-accounts.enabled=true")
      .run(c->{assertNull(c.getStartupFailure());assertTrue(c.containsBean("demoAccountSeeder"));});
  }
  @Test void productionOrMixedProfilesNeverCreateDemoSeeder() {
    for(String profile:new String[]{"prod","production","dev,prod","dev,production","local-e2e"})
      context(profile).withPropertyValues("app.demo-accounts.enabled=true", "DEMO_DEFAULT_PASSWORD="+java.util.UUID.randomUUID()+"Aa!").run(c->{
        assertNull(c.getStartupFailure());assertFalse(c.containsBean("demoAccountSeeder"));
        verifyNoInteractions(c.getBean(UserRepository.class));
      });
  }
  @Test void dockerDevelopmentIsExplicitAndStandaloneImageDefaultsToProduction() throws Exception {
    var yaml=new org.yaml.snakeyaml.Yaml();
    java.util.Map<?,?> compose=yaml.load(java.nio.file.Files.readString(java.nio.file.Path.of("docker-compose.yml")));
    var services=(java.util.Map<?,?>)compose.get("services");
    for(String service: new String[]{"mysql","backend"}) {
      var config=(java.util.Map<?,?>)services.get(service);
      assertEquals(java.util.List.of("dev"),config.get("profiles"));
    }
    var backend=(java.util.Map<?,?>)services.get("backend");
    var environment=(java.util.Map<?,?>)backend.get("environment");
    assertEquals("dev",environment.get("SPRING_PROFILES_ACTIVE"));
    assertTrue(java.nio.file.Files.readString(java.nio.file.Path.of("Dockerfile"))
        .contains("ENV SPRING_PROFILES_ACTIVE=production"));
  }
}
