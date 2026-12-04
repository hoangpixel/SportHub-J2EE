package com.sporthub.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.security.CustomUserDetailsService;
import com.sporthub.security.JwtAuthenticationFilter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    @org.springframework.beans.factory.annotation.Value(
            "#{environment.acceptsProfiles(T(org.springframework.core.env.Profiles).of('runtime'))}")
    private boolean installedRuntime;

    @org.springframework.beans.factory.annotation.Value("${FRONTEND_ORIGIN:http://localhost:5173}")
    private String frontendOrigin;

    private final CustomUserDetailsService userDetailsService;
    private final PasswordEncoder passwordEncoder;
    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final ObjectMapper objectMapper;

    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(
            DaoAuthenticationProvider authenticationProvider) {
        return new ProviderManager(authenticationProvider);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http, DaoAuthenticationProvider authenticationProvider) throws Exception {

        http.csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authenticationProvider(authenticationProvider)
                .authorizeHttpRequests(
                        auth ->
                                auth.requestMatchers(
                                                HttpMethod.POST,
                                                "/api/auth/password-reset/request",
                                                "/api/auth/password-reset/verify",
                                                "/api/auth/password-reset/reset")
                                        .permitAll()
                                        .requestMatchers(
                                                "/api/auth/register",
                                                "/api/auth/login",
                                                "/api/auth/google",
                                                "/error")
                                        .permitAll()
                                        .requestMatchers(
                                                "/swagger-ui.html",
                                                "/swagger-ui/**",
                                                "/v3/api-docs/**")
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.GET,
                                                "/api/ranks/leaderboard",
                                                "/api/ranks/users/{userId:[0-9]+}",
                                                "/api/ranks/users/{userId:[0-9]+}/sports/{sportId:[0-9]+}",
                                                "/api/ranks/sports/{sportId:[0-9]+}/leaderboard",
                                                "/api/user-sport-ranks/leaderboard",
                                                "/api/user-sport-ranks/users/{userId:[0-9]+}",
                                                "/api/user-sport-ranks/users/{userId:[0-9]+}/sports/{sportId:[0-9]+}",
                                                "/api/user-sport-ranks/sports/{sportId:[0-9]+}/leaderboard")
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.POST, "/api/payments/payos/webhook")
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.GET, "/api/reviews/public/latest")
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.GET,
                                                "/api/ranks/leaderboard",
                                                "/api/ranks/users/{userId:[0-9]+}",
                                                "/api/ranks/users/{userId:[0-9]+}/sports/{sportId:[0-9]+}",
                                                "/api/ranks/sports/{sportId:[0-9]+}/leaderboard",
                                                "/api/user-sport-ranks/leaderboard",
                                                "/api/user-sport-ranks/users/{userId:[0-9]+}",
                                                "/api/user-sport-ranks/users/{userId:[0-9]+}/sports/{sportId:[0-9]+}",
                                                "/api/user-sport-ranks/sports/{sportId:[0-9]+}/leaderboard",
                                                "/api/sports",
                                                "/api/sports/**",
                                                "/api/venues",
                                                "/api/venues/**",
                                                "/api/courts",
                                                "/api/courts/**",
                                                "/api/tournaments",
                                                "/api/tournaments/{id}",
                                                "/api/tournaments/{id}/bracket",
                                                "/api/tournaments/{id}/standings",
                                                "/api/season-rankings/sports/{sportId}/seasons",
                                                "/api/season-rankings/sports/{sportId}/current",
                                                "/api/season-rankings/seasons/{id}/leaderboard",
                                                "/api/open-play",
                                                "/api/open-play/{id}",
                                                "/api/time-slots")
                                        .permitAll()
                                        .requestMatchers("/ws-support", "/ws-support/**")
                                        .permitAll()
                                        .anyRequest()
                                        .authenticated())
                .exceptionHandling(
                        exception ->
                                exception
                                        .authenticationEntryPoint(
                                                (request, response, ex) -> {
                                                    response.setStatus(
                                                            HttpStatus.UNAUTHORIZED.value());
                                                    response.setContentType(
                                                            MediaType.APPLICATION_JSON_VALUE);
                                                    response.setCharacterEncoding(
                                                            StandardCharsets.UTF_8.name());

                                                    objectMapper.writeValue(
                                                            response.getWriter(),
                                                            new ErrorResponse(
                                                                    HttpStatus.UNAUTHORIZED.value(),
                                                                    "Chưa đăng nhập hoặc token không hợp lệ"));
                                                })
                                        .accessDeniedHandler(
                                                (request, response, ex) -> {
                                                    response.setStatus(
                                                            HttpStatus.FORBIDDEN.value());
                                                    response.setContentType(
                                                            MediaType.APPLICATION_JSON_VALUE);
                                                    response.setCharacterEncoding(
                                                            StandardCharsets.UTF_8.name());

                                                    objectMapper.writeValue(
                                                            response.getWriter(),
                                                            new ErrorResponse(
                                                                    HttpStatus.FORBIDDEN.value(),
                                                                    "Bạn không có quyền thực hiện chức năng này"));
                                                }))
                .addFilterBefore(
                        jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        configuration.setAllowedOrigins(
                installedRuntime
                        ? List.of(frontendOrigin)
                        : java.util.stream.Stream.of(frontendOrigin, "http://127.0.0.1:5173")
                                .distinct()
                                .toList());

        configuration.setAllowedMethods(
                List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));

        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type"));

        configuration.setAllowCredentials(false);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration("/**", configuration);

        return source;
    }
}
