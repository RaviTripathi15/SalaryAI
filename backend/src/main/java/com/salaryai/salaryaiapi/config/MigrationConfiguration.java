package com.salaryai.salaryaiapi.config;

import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;

/**
 * Operator-controlled Flyway activation.
 *
 * <p>Spring Boot's Flyway auto-configuration module is not on this application's
 * classpath; {@code flyway-core} and {@code flyway-database-postgresql} are
 * direct dependencies. This configuration is therefore the single Flyway
 * migration mechanism. It contributes a Flyway bean only for the explicit
 * migration or production profiles with Flyway enabled, and it declares an
 * explicit JPA dependency so Hibernate validation cannot initialize before the
 * migration bean finishes.</p>
 */
@Configuration
@Profile({"migration", "prod"})
@ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "true")
public class MigrationConfiguration {

    @Bean(initMethod = "migrate")
    Flyway migrationFlyway(DataSource dataSource, Environment environment) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations(environment.getProperty(
                        "spring.flyway.locations", "classpath:db/migration"))
                .schemas(environment.getProperty("spring.flyway.schemas", "public"))
                .baselineOnMigrate(false)
                .validateOnMigrate(true)
                .load();
    }

    @Bean
    static BeanFactoryPostProcessor flywayMigrationOrderingPostProcessor() {
        return beanFactory -> {
            if (beanFactory.containsBeanDefinition("migrationFlyway")
                    && beanFactory.containsBeanDefinition("entityManagerFactory")) {
                beanFactory.getBeanDefinition("entityManagerFactory")
                        .setDependsOn("migrationFlyway");
            }
        };
    }
}
