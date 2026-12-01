package com.salaryai.salaryaiapi.admin;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.salaryai.salaryaiapi.admin.dto.AdminLoginRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationException;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class PlatformAdminAuthControllerTest {

    private static final String SECRET = "Admin-Login-Unit-Secret-7f3a";
    private static final String SOURCE = "203.0.113.77";

    @Mock
    private PlatformAdminAuthenticationService authenticationService;

    @Mock
    private PlatformAdminRepository platformAdminRepository;

    @Mock
    private PlatformAdminLoginAttemptGuard loginAttemptGuard;

    @Mock
    private TrustedClientAddressResolver clientAddressResolver;

    @Mock
    private SecurityContextRepository securityContextRepository;

    @Mock
    private CsrfTokenRepository csrfTokenRepository;

    private final List<String> events = new ArrayList<>();

    private RecordingSessionStrategy sessionAuthenticationStrategy;
    private PlatformAdminAuthController controller;
    private MockMvc mockMvc;
    private Authentication authenticated;

    private Logger logger;
    private ListAppender<ILoggingEvent> appender;
    private Level originalLevel;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        events.clear();

        logger = (Logger) LoggerFactory.getLogger(PlatformAdminAuthController.class);
        originalLevel = logger.getLevel();
        logger.setLevel(Level.INFO);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        lenient().when(clientAddressResolver.resolve(any())).thenReturn(SOURCE);
        lenient().when(loginAttemptGuard.acquireSlot(SOURCE)).thenReturn(true);

        sessionAuthenticationStrategy = new RecordingSessionStrategy(events);

        authenticated = org.springframework.security.authentication
                .UsernamePasswordAuthenticationToken.authenticated(
                        "admin@example.com",
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_PLATFORM_ADMIN"))
                );

        PlatformAdmin admin = mock(PlatformAdmin.class);
        lenient().when(admin.getId()).thenReturn(9L);
        lenient().when(admin.getEmail()).thenReturn("admin@example.com");
        lenient().when(platformAdminRepository.findByEmail("admin@example.com"))
                .thenReturn(Optional.of(admin));

        controller = new PlatformAdminAuthController(
                authenticationService,
                platformAdminRepository,
                loginAttemptGuard,
                clientAddressResolver,
                sessionAuthenticationStrategy,
                securityContextRepository,
                csrfTokenRepository
        );
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
        logger.setLevel(originalLevel);
        appender.stop();
        SecurityContextHolder.clearContext();
    }

    @Test
    void successfulLoginRotatesSessionAndExpiresCsrfBeforeSavingContext()
            throws Exception {

        when(authenticationService.authenticate("admin@example.com", SECRET))
                .thenAnswer(invocation -> {
                    events.add("authentication");
                    return authenticated;
                });
        stubCsrfDeletionEvent();
        stubContextSaveEvent();

        MockHttpSession originalSession = new MockHttpSession();
        String originalSessionId = originalSession.getId();

        MvcResult result = mockMvc.perform(
                post("/api/v1/platform-admin/login")
                        .session(originalSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(SECRET))
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.email").value("admin@example.com"))
                .andExpect(jsonPath("$.role").value("PLATFORM_ADMIN"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn();

        String rotatedSessionId = result.getRequest().getSession(false).getId();
        assertThat(rotatedSessionId).isNotEqualTo(originalSessionId);
        assertThat(events).containsExactly(
                "authentication",
                "session-strategy",
                "csrf-expired",
                "context-saved"
        );
        assertThat(sessionAuthenticationStrategy.authentication).isSameAs(authenticated);
        verify(loginAttemptGuard).acquireSlot(SOURCE);
        assertLogsDoNotContain(SECRET, SOURCE);
    }

    @Test
    void failedLoginReturnsGenericUnauthorizedResponseWithoutSession() throws Exception {
        String wrongPassword = "wrong-" + SECRET;
        when(authenticationService.authenticate("admin@example.com", wrongPassword))
                .thenThrow(new BadCredentialsException(
                        "account-exists admin@example.com secret=" + SECRET));

        MvcResult result = mockMvc.perform(
                post("/api/v1/platform-admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(wrongPassword))
        )
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Invalid email or password."))
                .andExpect(jsonPath("$.error").value(not(containsString(SECRET))))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn();

        assertThat(result.getRequest().getSession(false)).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(events).isEmpty();
        verifyNoInteractions(securityContextRepository, csrfTokenRepository);
        assertLogsDoNotContain(SECRET, wrongPassword, SOURCE);
    }

    @Test
    void authenticatedWithoutPlatformAdminRoleIsRejectedGenerically() throws Exception {
        Authentication otherRole = org.springframework.security.authentication
                .UsernamePasswordAuthenticationToken.authenticated(
                        "admin@example.com",
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))
                );
        when(authenticationService.authenticate("admin@example.com", SECRET))
                .thenReturn(otherRole);

        mockMvc.perform(
                post("/api/v1/platform-admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(SECRET))
        )
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Invalid email or password."));

        assertThat(events).isEmpty();
        assertLogsDoNotContain(SECRET, SOURCE);
    }

    @Test
    void throttledLoginDoesNotInvokeAuthentication() {
        when(loginAttemptGuard.acquireSlot(SOURCE)).thenReturn(false);
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        ResponseEntity<?> result = controller.login(
                new AdminLoginRequest("admin@example.com", SECRET),
                request,
                response
        );

        assertThat(result.getStatusCode().value()).isEqualTo(429);
        assertThat(result.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL))
                .isEqualTo("no-store");
        assertThat(result.getBody()).isEqualTo(Map.of(
                "error", "Too many sign-in attempts. Try again later."
        ));
        verifyNoInteractions(authenticationService);
        assertLogsDoNotContain(SECRET, SOURCE);
    }

    @Test
    void limiterFailureReturnsGenericServiceUnavailable() {
        when(loginAttemptGuard.acquireSlot(SOURCE))
                .thenThrow(new PlatformAdminLoginAttemptGuard
                        .LoginLimiterUnavailableException(new RuntimeException("db-down")));

        ResponseEntity<?> result = controller.login(
                new AdminLoginRequest("admin@example.com", SECRET),
                new MockHttpServletRequest(),
                new MockHttpServletResponse()
        );

        assertThat(result.getStatusCode().value()).isEqualTo(503);
        assertThat(result.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL))
                .isEqualTo("no-store");
        assertThat(result.getBody()).isEqualTo(Map.of(
                "error", "Sign-in is temporarily unavailable. Please try again later."
        ));
        verifyNoInteractions(authenticationService);
        assertLogsDoNotContain(SECRET, SOURCE, "db-down");
    }

    @Test
    void unexpectedLimiterRuntimeFailureAlsoReturnsGenericServiceUnavailable() {
        when(loginAttemptGuard.acquireSlot(SOURCE))
                .thenThrow(new IllegalStateException("hidden-commit-detail"));

        ResponseEntity<?> result = controller.login(
                new AdminLoginRequest("admin@example.com", SECRET),
                new MockHttpServletRequest(),
                new MockHttpServletResponse()
        );

        assertThat(result.getStatusCode().value()).isEqualTo(503);
        assertThat(result.getBody()).isEqualTo(Map.of(
                "error", "Sign-in is temporarily unavailable. Please try again later."
        ));
        verifyNoInteractions(authenticationService);
        assertLogsDoNotContain(SECRET, SOURCE, "hidden-commit-detail");
    }

    @Test
    void logoutInvalidatesSessionClearsContextAndExpiresCsrf() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockHttpSession session = new MockHttpSession();
        request.setSession(session);

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authenticated);
        SecurityContextHolder.setContext(context);

        ResponseEntity<String> result = controller.logout(
                authenticated, request, response);

        assertThat(result.getStatusCode().value()).isEqualTo(200);
        assertThat(result.getBody()).isEqualTo("Logged out successfully.");
        assertThat(result.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL))
                .isEqualTo("no-store");
        assertThat(session.isInvalid()).isTrue();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(csrfTokenRepository).saveToken(isNull(), eq(request), eq(response));
        assertLogsDoNotContain(SECRET, SOURCE);
    }

    private void stubCsrfDeletionEvent() {
        doAnswer(invocation -> {
            events.add("csrf-expired");
            return null;
        }).when(csrfTokenRepository).saveToken(isNull(), any(), any());
    }

    private void stubContextSaveEvent() {
        doAnswer(invocation -> {
            events.add("context-saved");
            return null;
        }).when(securityContextRepository).saveContext(any(), any(), any());
    }

    private static String loginJson(String password) {
        return """
                {
                  "email": "admin@example.com",
                  "password": "%s"
                }
                """.formatted(password);
    }

    private List<String> messages() {
        return appender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    private void assertLogsDoNotContain(String... secrets) {
        assertThat(messages()).allSatisfy(message -> {
            for (String secret : secrets) {
                assertThat(message).doesNotContain(secret);
            }
        });
    }

    private static final class RecordingSessionStrategy
            implements SessionAuthenticationStrategy {

        private final ChangeSessionIdAuthenticationStrategy delegate =
                new ChangeSessionIdAuthenticationStrategy();
        private final List<String> events;

        private Authentication authentication;

        private RecordingSessionStrategy(List<String> events) {
            this.events = events;
            delegate.setAlwaysCreateSession(true);
        }

        @Override
        public void onAuthentication(
                Authentication authentication,
                HttpServletRequest request,
                HttpServletResponse response)
                throws SessionAuthenticationException {

            this.authentication = authentication;
            events.add("session-strategy");
            delegate.onAuthentication(authentication, request, response);
        }
    }
}
