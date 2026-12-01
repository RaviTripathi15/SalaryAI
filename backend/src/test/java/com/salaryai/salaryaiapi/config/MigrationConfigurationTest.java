package com.salaryai.salaryaiapi.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

class MigrationConfigurationTest {

    @Test
    void flywayBeanIsScopedToExplicitProfilesAndEnabledProperty() throws Exception {
        Profile profile = MigrationConfiguration.class.getAnnotation(Profile.class);
        assertThat(profile).isNotNull();
        assertThat(profile.value()).containsExactly("migration", "prod");

        ConditionalOnProperty condition =
                MigrationConfiguration.class.getAnnotation(ConditionalOnProperty.class);
        assertThat(condition).isNotNull();
        assertThat(condition.name()).containsExactly("spring.flyway.enabled");
        assertThat(condition.havingValue()).isEqualTo("true");

        Method method = MigrationConfiguration.class
                .getDeclaredMethod("migrationFlyway",
                        javax.sql.DataSource.class,
                        org.springframework.core.env.Environment.class);
        Bean bean = method.getAnnotation(Bean.class);
        assertThat(bean).isNotNull();
        assertThat(bean.initMethod()).isEqualTo("migrate");
    }

    @Test
    void entityManagerFactoryExplicitlyDependsOnFlywayInitializer() {
        BeanFactoryPostProcessor postProcessor =
                MigrationConfiguration.flywayMigrationOrderingPostProcessor();

        DefaultListableBeanFactory registry = new DefaultListableBeanFactory();
        registry.registerBeanDefinition(
                "migrationFlyway", new RootBeanDefinition(Object.class));
        RootBeanDefinition entityManagerFactory =
                new RootBeanDefinition(Object.class);
        registry.registerBeanDefinition("entityManagerFactory", entityManagerFactory);

        postProcessor.postProcessBeanFactory(registry);

        assertThat(entityManagerFactory.getDependsOn()).containsExactly("migrationFlyway");
    }
}
