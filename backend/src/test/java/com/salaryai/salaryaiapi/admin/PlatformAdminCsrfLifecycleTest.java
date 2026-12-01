package com.salaryai.salaryaiapi.admin;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real Spring Security filter-chain proof of platform-admin session/CSRF lifecycle. */
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=none")
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PlatformAdminCsrfLifecycleTest {

    private static final String CSRF_COOKIE = "XSRF-TOKEN";
    private static final String CSRF_HEADER = "X-XSRF-TOKEN";
    private static final String EMAIL = "admin@example.com";
    private static final String PASSWORD = "csrf-lifecycle-password";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PlatformAdminAuthenticationService authenticationService;

    @MockitoBean
    private PlatformAdminRepository platformAdminRepository;

    @MockitoBean
    private PlatformAdminLoginAttemptGuard loginAttemptGuard;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();

        lenient().when(loginAttemptGuard.acquireSlot(anyString())).thenReturn(true);

        Authentication authenticated = UsernamePasswordAuthenticationToken.authenticated(
                EMAIL,
                null,
                List.of(new SimpleGrantedAuthority("ROLE_PLATFORM_ADMIN")));
        lenient().when(authenticationService.authenticate(EMAIL, PASSWORD))
                .thenReturn(authenticated);

        PlatformAdmin admin = mock(PlatformAdmin.class);
        lenient().when(admin.getId()).thenReturn(9L);
        lenient().when(admin.getEmail()).thenReturn(EMAIL);
        lenient().when(platformAdminRepository.findByEmail(EMAIL))
                .thenReturn(Optional.of(admin));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void loginRotatesSessionExpiresPreLoginCsrfAndLogoutExpiresFreshCsrf()
            throws Exception {

        MvcResult csrfResult = mockMvc.perform(get("/api/v1/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie oldCookie = csrfResult.getResponse().getCookie(CSRF_COOKIE);
        assertThat(oldCookie).isNotNull();
        String oldToken = oldCookie.getValue();

        MockHttpSession originalSession = new MockHttpSession();
        String originalSessionId = originalSession.getId();

        MvcResult loginResult = mockMvc.perform(
                post("/api/v1/platform-admin/login")
                        .session(originalSession)
                        .cookie(oldCookie)
                        .header(CSRF_HEADER, oldToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson()))
                .andExpect(status().isOk())
                .andReturn();

        MockHttpSession rotatedSession =
                (MockHttpSession) loginResult.getRequest().getSession(false);
        assertThat(rotatedSession).isNotNull();
        assertThat(rotatedSession.getId()).isNotEqualTo(originalSessionId);

        Cookie expiredCsrf = loginResult.getResponse().getCookie(CSRF_COOKIE);
        assertThat(expiredCsrf).isNotNull();
        assertThat(expiredCsrf.getValue()).isEmpty();
        assertThat(expiredCsrf.getMaxAge()).isZero();

        MvcResult freshCsrfResult = mockMvc.perform(
                get("/api/v1/csrf").session(rotatedSession))
                .andExpect(status().isOk())
                .andReturn();
        Cookie freshCookie = freshCsrfResult.getResponse().getCookie(CSRF_COOKIE);
        assertThat(freshCookie).isNotNull();
        String freshToken = freshCookie.getValue();
        assertThat(freshToken).isNotBlank().isNotEqualTo(oldToken);

        mockMvc.perform(
                post("/api/v1/platform-admin/logout")
                        .session(rotatedSession)
                        .cookie(freshCookie)
                        .header(CSRF_HEADER, oldToken))
                .andExpect(status().isForbidden());

        MvcResult logoutResult = mockMvc.perform(
                post("/api/v1/platform-admin/logout")
                        .session(rotatedSession)
                        .cookie(freshCookie)
                        .header(CSRF_HEADER, freshToken))
                .andExpect(status().isOk())
                .andReturn();

        Cookie logoutCsrf = logoutResult.getResponse().getCookie(CSRF_COOKIE);
        assertThat(logoutCsrf).isNotNull();
        assertThat(logoutCsrf.getValue()).isEmpty();
        assertThat(logoutCsrf.getMaxAge()).isZero();
        assertThat(rotatedSession.isInvalid()).isTrue();
    }

    @Test
    void loginWithoutCsrfTokenIsRejectedByRealFilterChain() throws Exception {
        mockMvc.perform(
                post("/api/v1/platform-admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson()))
                .andExpect(status().isForbidden());
    }

    private static String loginJson() {
        return """
                {
                  "email": "%s",
                  "password": "%s"
                }
                """.formatted(EMAIL, PASSWORD);
    }
}
