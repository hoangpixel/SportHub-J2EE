package com.sporthub.controller;

import com.sporthub.config.SecurityConfig;
import com.sporthub.constant.Permissions;
import com.sporthub.dto.response.VenueGeocodeLocation;
import com.sporthub.entity.Role;
import com.sporthub.entity.User;
import com.sporthub.entity.UserRole;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.VenueGeocoderBusyException;
import com.sporthub.exception.VenueGeocoderUnavailableException;
import com.sporthub.repository.UserRepository;
import com.sporthub.security.CustomUserDetailsService;
import com.sporthub.security.JwtAuthenticationFilter;
import com.sporthub.security.JwtService;
import com.sporthub.service.VenueGeocodingService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.jsonwebtoken.MalformedJwtException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.Optional;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(VenueGeocodingController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class VenueGeocodingControllerTest {
    private static final String BODY =
            """
            {"street":"123 Street","ward":"Ward","city":"City"}
            """;
    @Autowired private MockMvc mvc;
    @MockBean private VenueGeocodingService geocoder;
    @MockBean private UserRepository users;
    @MockBean private CustomUserDetailsService detailsService;
    @MockBean private PasswordEncoder passwordEncoder;
    @MockBean private JwtService jwtService;

    @ParameterizedTest
    @ValueSource(strings = {"OWNER", "ADMIN"})
    void managersWithPermissionReceiveNetCompatibleCoordinates(String role) throws Exception {
        account(role);
        when(geocoder.search("123 Street, Ward, City, Vietnam"))
                .thenReturn(
                        new VenueGeocodeLocation(
                                new BigDecimal("10.7761234"),
                                new BigDecimal("106.7012345"),
                                "Street"));
        mvc.perform(authorized(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.location.latitude").value(10.7761234))
                .andExpect(jsonPath("$.location.longitude").value(106.7012345))
                .andExpect(jsonPath("$.location.displayName").value("Street"));
        verify(geocoder).search("123 Street, Ward, City, Vietnam");
    }

    @Test
    void anonymousRequestsReturnTheExisting401Envelope() throws Exception {
        mvc.perform(
                        post("/api/owner/venues/geocode")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        verifyNoInteractions(geocoder, users);
    }

    @Test
    void invalidBearerTokensAreRejectedByTheExistingJwtFilter() throws Exception {
        when(jwtService.extractUsername("invalid"))
                .thenThrow(new MalformedJwtException("Invalid JWT"));
        mvc.perform(
                        post("/api/owner/venues/geocode")
                                .header("Authorization", "Bearer invalid")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        verifyNoInteractions(geocoder, users);
    }

    @Test
    void roleAloneDoesNotGrantTheRequiredPermission() throws Exception {
        mvc.perform(
                        post("/api/owner/venues/geocode")
                                .with(user("manager").roles("OWNER"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        verifyNoInteractions(geocoder, users);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STAFF", "USER"})
    void viewingPermissionDoesNotPermitNonManagerRoles(String role) throws Exception {
        account(role);
        mvc.perform(authorized(BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        verifyNoInteractions(geocoder);
    }

    @Test
    void missingAccountCannotPerformLookups() throws Exception {
        when(users.findWithRolesByUsername("manager")).thenReturn(Optional.empty());
        mvc.perform(authorized(BODY)).andExpect(status().isForbidden());
        verifyNoInteractions(geocoder);
    }

    @Test
    void inactiveOwnerCannotPerformLookups() throws Exception {
        User account = account("OWNER");
        account.setStatus(UserStatus.INACTIVE);
        mvc.perform(authorized(BODY)).andExpect(status().isForbidden());
        verifyNoInteractions(geocoder);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"street\":\"123 Street\",\"city\":\"City\"}",
                "{\"street\":\"1\",\"ward\":\"Ward\",\"city\":\"City\"}",
                "{\"street\":\"123 Street\",\"ward\":\"   \",\"district\":\" \",\"city\":\"City\"}",
                "{\"street\":\"123 Street\",\"district\":\"District\",\"city\":\" \",\"areaProvided\":true}"
            })
    void incompleteAddressesReturnValidationErrorsBeforeProviderCalls(String body)
            throws Exception {
        mvc.perform(authorized(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors").isMap());
        verifyNoInteractions(geocoder, users);
    }

    @ParameterizedTest
    @ValueSource(strings = {"street", "ward", "district", "city"})
    void oversizedFieldsAreRejectedBeforeProviderCalls(String field) throws Exception {
        ObjectNode body = (ObjectNode) new ObjectMapper().readTree(BODY);
        body.put(field, "x".repeat("street".equals(field) ? 256 : 101));
        mvc.perform(authorized(body.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors." + field).isString());
        verifyNoInteractions(geocoder, users);
    }

    @Test
    void districtOnlyAddressesAndTrimmedInputAreAccepted() throws Exception {
        account("OWNER");
        mvc.perform(
                        authorized(
                                "{\"street\":\" 123 Street \",\"district\":\" District \",\"city\":\" City \"}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"location\":null}", true));
        verify(geocoder).search("123 Street, District, City, Vietnam");
    }

    @Test
    void emptyResultsHaveAnExplicitNullLocation() throws Exception {
        account("OWNER");
        mvc.perform(authorized(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.location").value(nullValue()))
                .andExpect(content().json("{\"location\":null}", true));
    }

    @Test
    void busyServiceReturns429WithRetryAfter() throws Exception {
        account("OWNER");
        when(geocoder.search(anyString())).thenThrow(new VenueGeocoderBusyException());
        mvc.perform(authorized(BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "2"))
                .andExpect(jsonPath("$.status").value(429));
    }

    @Test
    void providerFailureIs503WithoutLeakingUpstreamDetails() throws Exception {
        account("OWNER");
        when(geocoder.search(anyString()))
                .thenThrow(
                        new VenueGeocoderUnavailableException(
                                new Exception("private provider details")));
        mvc.perform(authorized(BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Không thể tìm địa chỉ lúc này. Bạn vẫn có thể chọn vị trí trên bản đồ."));
    }

    private MockHttpServletRequestBuilder authorized(String body) {
        return post("/api/owner/venues/geocode")
                .with(
                        user("manager")
                                .authorities(new SimpleGrantedAuthority(Permissions.VIEW_VENUES)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private User account(String roleName) {
        User account = new User();
        account.setId(7L);
        account.setUsername("manager");
        Role role = new Role();
        role.setName(roleName);
        UserRole link = new UserRole();
        link.setRole(role);
        account.getUserRoles().add(link);
        when(users.findWithRolesByUsername("manager")).thenReturn(Optional.of(account));
        return account;
    }
}
