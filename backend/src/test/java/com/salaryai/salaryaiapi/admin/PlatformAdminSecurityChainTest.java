package com.salaryai.salaryaiapi.admin;

import com.salaryai.salaryaiapi.organization.OrganizationLoginAuthenticationToken;
import com.salaryai.salaryaiapi.organization.OrganizationPrincipal;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=none")
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PlatformAdminSecurityChainTest {

    private static final String CSRF_COOKIE = "XSRF-TOKEN";
    private static final String CSRF_HEADER = "X-XSRF-TOKEN";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PlatformAdminRepository platformAdminRepository;

    @MockitoBean
    private OrganizationRepository organizationRepository;

    @MockitoBean
    private PlatformAdminLoginAttemptGuard loginAttemptGuard;

    @BeforeEach
    void permitLoginAttempts() {
        when(loginAttemptGuard.acquireSlot(anyString())).thenReturn(true);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void csrfCookieUsesHardenedContractCompatibleWithFrontend() throws Exception {
        CsrfTokens csrf = freshCsrfTokens();

        assertThat(csrf.cookie().getName()).isEqualTo(CSRF_COOKIE);
        assertThat(csrf.cookie().isHttpOnly()).isTrue();
        assertThat(csrf.cookie().getSecure()).isFalse();
        assertThat(csrf.cookie().getPath()).isEqualTo("/");

        Cookie hardenedCookie = mockMvc.perform(get("/api/v1/csrf"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getCookie(CSRF_COOKIE);
        assertThat(hardenedCookie).isNotNull();
        assertThat(hardenedCookie.getAttribute("SameSite")).isEqualTo("Lax");
    }

    @Test
    void livenessProbeIsPublicAndDoesNotExposeDetails() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.details").doesNotExist());
    }

    @Test
    void readinessProbeIsPublicAndIncludesDatabaseWithoutDetails() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.details").doesNotExist());
    }

    @Test
    void setupEndpointIsDeniedEvenWithPlatformAdminSession() throws Exception {
        CsrfTokens csrf = freshCsrfTokens();

        mockMvc.perform(
                post("/api/v1/platform-admin/setup")
                        .session(sessionFor(platformAdminAuthentication()))
                        .cookie(csrf.cookie())
                        .header(CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
        ).andExpect(status().isForbidden());
    }

    @Test
    void platformAdminLoginRemainsPublicAndReturnsGenericUnauthorized()
            throws Exception {

        CsrfTokens csrf = freshCsrfTokens();

        mockMvc.perform(
                post("/api/v1/platform-admin/login")
                        .cookie(csrf.cookie())
                        .header(CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "admin@example.com",
                                  "password": "wrong-password"
                                }
                                """)
        )
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Invalid email or password."))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }

    @Test
    void platformAdminEndpointsRequirePlatformAdminRole() throws Exception {
        mockMvc.perform(get("/api/v1/platform-admin/me"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/platform-admin/me")
                        .session(sessionFor(organizationAuthentication())))
                .andExpect(status().isForbidden());
    }

    @Test
    void platformAdminSessionCanAccessOwnEndpoint() throws Exception {
        PlatformAdmin admin = mock(PlatformAdmin.class);
        when(admin.getId()).thenReturn(9L);
        when(admin.getEmail()).thenReturn("admin@example.com");
        when(platformAdminRepository.findByEmail("admin@example.com"))
                .thenReturn(Optional.of(admin));

        mockMvc.perform(get("/api/v1/platform-admin/me")
                        .session(sessionFor(platformAdminAuthentication())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.email").value("admin@example.com"))
                .andExpect(jsonPath("$.role").value("PLATFORM_ADMIN"));
    }

    @Test
    void organizationAndPlatformAdminBoundariesRemainSeparate() throws Exception {
        mockMvc.perform(get("/api/v1/organizations/me")
                        .session(sessionFor(platformAdminAuthentication())))
                .andExpect(status().isForbidden());

        when(organizationRepository.existsByIdAndStatus(7L, "APPROVED"))
                .thenReturn(true);

        mockMvc.perform(get("/api/v1/organizations/me")
                        .session(sessionFor(organizationAuthentication())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.role").value("ORGANIZATION_ADMIN"));
    }

    private CsrfTokens freshCsrfTokens() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/csrf"))
                .andExpect(status().isOk())
                .andReturn();

        Cookie cookie = result.getResponse().getCookie(CSRF_COOKIE);
        assertThat(cookie).isNotNull();

        return new CsrfTokens(cookie, cookie.getValue());
    }

    private static Authentication platformAdminAuthentication() {
        return UsernamePasswordAuthenticationToken.authenticated(
                "admin@example.com",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_PLATFORM_ADMIN"))
        );
    }

    private static Authentication organizationAuthentication() {
        return OrganizationLoginAuthenticationToken.authenticated(
                new OrganizationPrincipal(
                        7L,
                        "Acme",
                        "acme@example.com"
                )
        );
    }

    private static MockHttpSession sessionFor(Authentication authentication) {
        MockHttpSession session = new MockHttpSession();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                context
        );
        return session;
    }

    private record CsrfTokens(Cookie cookie, String token) {
    }
}
