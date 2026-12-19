package com.sporthub.controller;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.sporthub.config.SecurityConfig;
import com.sporthub.security.*;
import com.sporthub.service.AdminRankService;
import com.sporthub.repository.AdminRankRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.data.domain.Page;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class AdminRankSecurityTest {
    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, AdminRankErrors.class})
    static class Config {
        @Bean
        AdminRankRepository repo() {
            return mock(AdminRankRepository.class);
        }

        @Bean
        EntityManager em() {
            return mock(EntityManager.class);
        }

        @Bean
        AdminRankController controller(AdminRankRepository repo, EntityManager em) {

            var service = new AdminRankService(repo);
            ReflectionTestUtils.setField(service, "em", em);
            return new AdminRankController(service);
        }

        @Bean
        CustomUserDetailsService details() {
            return mock(CustomUserDetailsService.class);
        }

        @Bean
        JwtService jwt() {
            return mock(JwtService.class);
        }

        @Bean
        PasswordEncoder encoder() {
            return mock(PasswordEncoder.class);
        }

        @Bean
        JwtAuthenticationFilter filter(JwtService jwt, CustomUserDetailsService details) {
            return new JwtAuthenticationFilter(jwt, details);
        }

        @Bean
        ObjectMapper mapper() {
            return new ObjectMapper().findAndRegisterModules();
        }
    }

    AnnotationConfigWebApplicationContext context;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        context = new AnnotationConfigWebApplicationContext();
        context.getEnvironment()
                .getPropertySources()
                .addFirst(
                        new org.springframework.core.env.MapPropertySource(
                                "offline-jwt",
                                Map.of(
                                        "jwt.expiration",
                                        "60000",
                                        "jwt.secret",
                                        "test-only-unused")));
        context.setServletContext(new MockServletContext());
        context.register(Config.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach
    void close() {
        context.close();
    }

    void bearer() {

        var user =
                new CustomUserDetails(
                        7L,
                        "operator",
                        "operator@test.invalid",
                        "",
                        true,
                        List.of(
                                new org.springframework.security.core.authority
                                        .SimpleGrantedAuthority("ROLE_ADMIN"),
                                new org.springframework.security.core.authority
                                        .SimpleGrantedAuthority("VIEW_USER_SPORT_RANKS")));
        when(context.getBean(JwtService.class).extractUsername("offline-token"))
                .thenReturn("operator");
        when(context.getBean(CustomUserDetailsService.class).loadUserByUsername("operator"))
                .thenReturn(user);
        when(context.getBean(JwtService.class).isTokenValid("offline-token", user))
                .thenReturn(true);
    }

    @Test
    void anonymousIsRejectedByActualSecurityFilterBeforeService() throws Exception {
        mvc.perform(get("/api/admin/user-sport-ranks")).andExpect(status().isUnauthorized());
        verifyNoInteractions(
                context.getBean(EntityManager.class), context.getBean(AdminRankRepository.class));
    }

    @Test
    void currentPersistedGrantRevocationOverridesAdminAndTokenAuthorities() throws Exception {
        bearer();
        var grant = mock(Query.class, RETURNS_SELF);
        when(context.getBean(EntityManager.class).createNativeQuery(anyString())).thenReturn(grant);
        when(grant.getResultList()).thenReturn(List.of(1L), List.of());
        when(context.getBean(AdminRankRepository.class).search(any(), any(), any(), any()))
                .thenReturn(Page.empty(org.springframework.data.domain.PageRequest.of(0, 20)));
        mvc.perform(
                        get("/api/admin/user-sport-ranks")
                                .header("Authorization", "Bearer offline-token"))
                .andExpect(status().isOk());
        mvc.perform(
                        get("/api/admin/user-sport-ranks")
                                .header("Authorization", "Bearer offline-token"))
                .andExpect(status().isForbidden());
        verify(context.getBean(AdminRankRepository.class), times(1))
                .search(any(), any(), any(), any());
    }
}
