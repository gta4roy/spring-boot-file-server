package com.fileserver.config;

import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import javax.sql.DataSource;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Ensures the SQLite parent directory exists before Hikari opens a connection.
 * SQLite will create the database file itself; it will not create missing folders.
 */
@Configuration
public class SqliteDataSourceConfig {

    @Bean
    @Primary
    public DataSource dataSource(DataSourceProperties properties, AppProperties appProperties)
            throws IOException {
        if (appProperties.metadataDbPath().getParent() != null) {
            Files.createDirectories(appProperties.metadataDbPath().getParent());
        }
        HikariDataSource dataSource = DataSourceBuilder.create()
                .type(HikariDataSource.class)
                .driverClassName(properties.determineDriverClassName())
                .url(properties.determineUrl())
                .build();
        dataSource.setMaximumPoolSize(4);
        dataSource.setConnectionInitSql("PRAGMA busy_timeout=5000");
        dataSource.setPoolName("sqlite-metadata");
        return dataSource;
    }
}
