package com.fileserver;

import com.fileserver.config.DotEnvLoader;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the File Upload and Storage Server.
 *
 * <p>Startup flow:
 * <ol>
 *   <li>Load {@code config/.env} into system properties (without overriding real env vars).</li>
 *   <li>Spring Boot binds {@code app.*} settings, JDBC (SQLite), and the web server.</li>
 *   <li>{@code StorageInitializer} creates storage/temp/data directories.</li>
 *   <li>{@code SqliteFileMetadataRepository} creates the metadata table if missing.</li>
 * </ol>
 */
@SpringBootApplication
public class FileUploadApplication {

    public static void main(String[] args) {
        DotEnvLoader.loadDefault();
        SpringApplication.run(FileUploadApplication.class, args);
    }
}
