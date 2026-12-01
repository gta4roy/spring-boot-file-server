package com.fileserver.config;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.MultipartConfigElement;
import java.io.IOException;
import java.nio.file.Files;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.servlet.MultipartConfigFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Wires configuration, validates settings, and applies multipart size limits
 * derived from {@code MAX_FILE_SIZE_MB} plus a 1 MiB encoding overhead.
 */
@Configuration
@EnableConfigurationProperties(AppProperties.class)
public class AppConfiguration implements WebMvcConfigurer {

    private final AppProperties properties;

    public AppConfiguration(AppProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void initialize() throws IOException {
        properties.validate();
        Files.createDirectories(properties.storagePath());
        Files.createDirectories(properties.tempPath());
        if (properties.metadataDbPath().getParent() != null) {
            Files.createDirectories(properties.metadataDbPath().getParent());
        }
    }

    @Bean
    public MultipartConfigElement multipartConfigElement() {
        MultipartConfigFactory factory = new MultipartConfigFactory();
        factory.setMaxFileSize(DataSize.ofBytes(properties.maxFileSizeBytes()));
        factory.setMaxRequestSize(DataSize.ofBytes(properties.maxRequestSizeBytes()));
        factory.setFileSizeThreshold(DataSize.ofBytes(0));
        return factory.createMultipartConfig();
    }
}
