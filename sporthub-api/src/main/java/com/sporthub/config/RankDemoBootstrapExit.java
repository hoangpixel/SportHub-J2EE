package com.sporthub.config;
/** Bootstrap exits after verified Boot readiness, before the runtime phase is launched. */
@org.springframework.context.annotation.Configuration(proxyBeanMethods=false)
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="sporthub.development.rank-demo-install",havingValue="true")
class RankDemoBootstrapExit {
 @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
 void done(org.springframework.boot.context.event.ApplicationReadyEvent event){
  if(!RankDemoMode.install(event.getApplicationContext().getEnvironment()))throw new IllegalStateException("RANK_DEMO_BOOTSTRAP_IDENTITY_REQUIRED");
  System.out.println("RANK_DEMO_V12_BOOTSTRAP_VERIFIED");
  event.getApplicationContext().close();
 }
}
