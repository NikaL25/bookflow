package com.bookflow.auth.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.autoconfigure.jdbc.JdbcConnectionDetails;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Binds {@code spring.datasource.hikari.*} onto {@link HikariConfig} rather than {@link HikariDataSource}
 * directly. This prevents Spring Boot's JavaBeanBinder from invoking {@link HikariDataSource#getConnection()}
 * when environment variables such as {@code SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT} are present,
 * which would otherwise initialize and seal the pool before remaining Hikari properties are bound.
 */
@Configuration
public class HikariDataSourceConfig {

    @Bean
    @ConfigurationProperties(prefix = "spring.datasource.hikari")
    public HikariConfig hikariConfig() {
        return new HikariConfig();
    }

    @Bean
    public HikariDataSource dataSource(
            ObjectProvider<JdbcConnectionDetails> connectionDetailsProvider,
            DataSourceProperties dataSourceProperties,
            HikariConfig hikariConfig
    ) {
        JdbcConnectionDetails connectionDetails = connectionDetailsProvider.getIfAvailable();
        if (connectionDetails != null) {
            hikariConfig.setJdbcUrl(connectionDetails.getJdbcUrl());
            hikariConfig.setUsername(connectionDetails.getUsername());
            hikariConfig.setPassword(connectionDetails.getPassword());
            if (connectionDetails.getDriverClassName() != null) {
                hikariConfig.setDriverClassName(connectionDetails.getDriverClassName());
            }
        } else {
            hikariConfig.setJdbcUrl(dataSourceProperties.determineUrl());
            hikariConfig.setUsername(dataSourceProperties.determineUsername());
            hikariConfig.setPassword(dataSourceProperties.determinePassword());
            String driver = dataSourceProperties.determineDriverClassName();
            if (driver != null && !driver.isBlank()) {
                hikariConfig.setDriverClassName(driver);
            }
        }
        return new HikariDataSource(hikariConfig);
    }
}
