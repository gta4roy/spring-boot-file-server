package com.fileserver.web;

import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;

/**
 * Streams a file and deletes it when the stream is closed. Used for decrypted
 * plaintext temp files so they do not linger after download.
 */
public class DeletingFileSystemResource extends FileSystemResource {

    private static final Logger log = LoggerFactory.getLogger(DeletingFileSystemResource.class);

    private final Path path;

    public DeletingFileSystemResource(Path path) {
        super(path);
        this.path = path;
    }

    @Override
    public InputStream getInputStream() throws IOException {
        return new FilterInputStream(Files.newInputStream(path)) {
            @Override
            public void close() throws IOException {
                try {
                    super.close();
                } finally {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ex) {
                        log.warn("Failed to delete temp download {}: {}", path, ex.getMessage());
                    }
                }
            }
        };
    }

    @Override
    public File getFile() {
        return path.toFile();
    }
}
