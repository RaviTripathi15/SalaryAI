package com.salaryai.salaryaiapi.admin;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.boot.DefaultApplicationArguments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlatformAdminBootstrapRunnerTest {

    private static final String SECRET = "Bootstrap-Runner-Test-Secret-7f3a";

    @Mock
    private PlatformAdminService platformAdminService;

    private Logger logger;
    private ListAppender<ILoggingEvent> appender;
    private Level originalLevel;

    @BeforeEach
    void setUp() {
        logger = (Logger) LoggerFactory.getLogger(PlatformAdminBootstrapRunner.class);
        originalLevel = logger.getLevel();
        logger.setLevel(Level.INFO);

        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
        logger.setLevel(originalLevel);
        appender.stop();
    }

    @Test
    void disabledBootstrapDoesNotCallService() {
        runner(false, "admin@example.com", SECRET).run(arguments());

        verifyNoInteractions(platformAdminService);
        assertThat(messages())
                .anySatisfy(message -> assertThat(message)
                        .contains("credential-properties-ignored"));
    }

    @Test
    void missingEmailFailsWithGenericMessage() {
        assertThatThrownBy(() -> runner(true, "  ", SECRET).run(arguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Platform-admin bootstrap email configuration is invalid.")
                .hasMessageNotContaining(SECRET);

        verifyNoInteractions(platformAdminService);
    }

    @Test
    void invalidEmailFailsWithGenericMessage() {
        assertThatThrownBy(() -> runner(true, "not-an-email", SECRET).run(arguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Platform-admin bootstrap email configuration is invalid.")
                .hasMessageNotContaining(SECRET)
                .hasMessageNotContaining("not-an-email");

        verifyNoInteractions(platformAdminService);
    }

    @Test
    void invalidPasswordFailsWithGenericMessageAndIsNotLogged() {
        assertThatThrownBy(() -> runner(true, "admin@example.com", "short").run(arguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Platform-admin bootstrap password configuration is invalid.")
                .hasMessageNotContaining("short");

        verifyNoInteractions(platformAdminService);
        assertLogsDoNotContainSecrets();
    }

    @Test
    void validBootstrapNormalizesEmailAndDoesNotLogPassword() {
        PlatformAdmin admin = org.mockito.Mockito.mock(PlatformAdmin.class);
        when(admin.getId()).thenReturn(9L);
        when(admin.getEmail()).thenReturn("admin@example.com");
        when(platformAdminService.createInitialAdmin("admin@example.com", SECRET))
                .thenReturn(admin);

        runner(true, "  Admin@Example.COM  ", SECRET).run(arguments());

        verify(platformAdminService).createInitialAdmin("admin@example.com", SECRET);
        assertThat(messages())
                .anySatisfy(message -> assertThat(message)
                        .contains("PLATFORM_ADMIN_BOOTSTRAP_CREATED"));
        assertLogsDoNotContainSecrets();
    }

    @Test
    void staleCredentialsAfterConsumptionFailClosed() {
        when(platformAdminService.createInitialAdmin("admin@example.com", SECRET))
                .thenThrow(new PlatformAdminService.SetupAlreadyCompletedException());

        assertThatThrownBy(() -> runner(true, "admin@example.com", SECRET).run(arguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("still configured")
                .hasMessageNotContaining(SECRET);

        assertLogsDoNotContainSecrets();
    }

    @Test
    void duplicateEmailFailureIsNotSwallowedOrLoggedWithSecrets() {
        when(platformAdminService.createInitialAdmin("admin@example.com", SECRET))
                .thenThrow(new PlatformAdminService.DuplicateBootstrapAdminEmailException());

        assertThatThrownBy(() -> runner(true, "admin@example.com", SECRET).run(arguments()))
                .isInstanceOf(PlatformAdminService.DuplicateBootstrapAdminEmailException.class)
                .hasMessage("The configured bootstrap email is already in use.")
                .hasMessageNotContaining(SECRET);

        assertLogsDoNotContainSecrets();
    }

    private PlatformAdminBootstrapRunner runner(
            boolean enabled, String email, String password) {

        return new PlatformAdminBootstrapRunner(
                platformAdminService, enabled, email, password);
    }

    private static DefaultApplicationArguments arguments() {
        return new DefaultApplicationArguments(new String[0]);
    }

    private java.util.List<String> messages() {
        return appender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    private void assertLogsDoNotContainSecrets() {
        assertThat(messages())
                .allSatisfy(message -> assertThat(message).doesNotContain(SECRET));
    }
}
