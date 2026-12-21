package com.salaryai.salaryaiapi.config;

import com.salaryai.salaryaiapi.admin.PlatformAdminUserDetailsService;
import com.salaryai.salaryaiapi.organization.OrganizationAuthenticationProvider;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class SecurityConfigMigrationProfileTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(TestDependencies.class, SecurityConfig.class);

    @Test
    void nonWebContextKeepsPasswordEncoderButSkipsServletSecurityFilterChain() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(PasswordEncoder.class);
            assertThat(context).doesNotHaveBean(SecurityFilterChain.class);
        });
    }

    @Configuration
    static class TestDependencies {
        @Bean
        PlatformAdminUserDetailsService platformAdminUserDetailsService() {
            return mock(PlatformAdminUserDetailsService.class);
        }

        @Bean
        OrganizationAuthenticationProvider organizationAuthenticationProvider() {
            return mock(OrganizationAuthenticationProvider.class);
        }
    }
}
