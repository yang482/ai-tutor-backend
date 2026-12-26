package com.aitutor;

import org.flywaydb.core.Flyway;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

final class MigrateTestDatabase implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override
    public void initialize(ConfigurableApplicationContext context) {
        var properties = context.getEnvironment();
        Flyway.configure()
            .dataSource(properties.getRequiredProperty("spring.datasource.url"),
                properties.getRequiredProperty("spring.datasource.username"),
                properties.getRequiredProperty("spring.datasource.password"))
            .load().migrate();
    }
}
