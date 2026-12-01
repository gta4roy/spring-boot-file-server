package com.fileserver;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class EncryptionDisabledTest {

    @TempDir
    static Path tempRoot;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("STORAGE_DIR", () -> tempRoot.resolve("files").toString());
        registry.add("TEMP_DIR", () -> tempRoot.resolve("tmp").toString());
        registry.add("METADATA_DB", () -> tempRoot.resolve("meta.db").toString());
        registry.add("ENCRYPTION_ENABLED", () -> "false");
        registry.add("ENCRYPTION_KEY", () -> "");
        registry.add("app.storage-dir", () -> tempRoot.resolve("files").toString());
        registry.add("app.temp-dir", () -> tempRoot.resolve("tmp").toString());
        registry.add("app.metadata-db", () -> tempRoot.resolve("meta.db").toString());
        registry.add("app.encryption-enabled", () -> "false");
        registry.add("app.encryption-key", () -> "");
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + tempRoot.resolve("meta.db"));
    }

    @Autowired
    private MockMvc mvc;

    @Test
    void encryptTrueIsRejectedWhenGloballyDisabled() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "a.txt", "text/plain", "hi".getBytes());
        mvc.perform(multipart("/api/v1/files").file(file).param("encrypt", "true"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }
}
