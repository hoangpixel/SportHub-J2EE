package com.sporthub.controller;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.sporthub.service.SeasonRankReadService;
import com.sporthub.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.*;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.security.authentication.*;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.List;

class SeasonRankReadControllerTest {
    SeasonRankReadService service = mock(SeasonRankReadService.class);
    SeasonRankReadController controller;
    MockMvc mvc;
    UsernamePasswordAuthenticationToken actor =
            new UsernamePasswordAuthenticationToken("actor", "unused", List.of());

    @BeforeEach
    void setup() {
        var factory = new ProxyFactory(new SeasonRankReadController(service));
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        controller = (SeasonRankReadController) factory.getProxy();
        mvc =
                MockMvcBuilders.standaloneSetup(controller)
                        .setControllerAdvice(new GlobalExceptionHandler())
                        .build();
        SecurityContextHolder.getContext().setAuthentication(actor);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void routesUseAuthenticatedActorAndExplicitScope() throws Exception {
        when(service.seasons("actor", 2, null, 1, 20))
                .thenReturn(new SeasonRankReadService.Page<>(List.of(), 0, 1, 20));
        mvc.perform(get("/api/ranks/sports/2/seasons").principal(actor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/ranks/sports/2/seasons/8/me").principal(actor))
                .andExpect(status().isOk());
        verify(service).own("actor", 2, 8);
        mvc.perform(
                        get("/api/ranks/sports/2/seasons/8/leaderboard")
                                .param("page", "2")
                                .principal(actor))
                .andExpect(status().isOk());
        verify(service).leaderboard("actor", 2, 8, 2, 20);
    }

    @Test
    void anonymousCannotReadAnotherOrOwnSeason() {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new AnonymousAuthenticationToken(
                                "key",
                                "anonymous",
                                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));
        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () -> controller.mine(actor, 2, 8));
        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () -> controller.list(actor, 2, null, 1, 20));
        verifyNoInteractions(service);
    }

    @Test
    void unavailableMappingReturnsSanitized503NotEmptyData() throws Exception {
        when(service.current("actor", 2))
                .thenThrow(new IllegalArgumentException("private schema details"));
        mvc.perform(get("/api/ranks/sports/2/seasons/current").principal(actor))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().json("{\"code\":\"SEASON_READ_NOT_READY\"}"));
    }
}
