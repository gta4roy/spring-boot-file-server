package com.fileserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fileserver.encryption.EncryptionService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class FileApiIntegrationTest {

    private static final String TEST_KEY = "a".repeat(64);

    @TempDir
    static Path tempRoot;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        Path base = tempRoot;
        registry.add("APP_PORT", () -> "0");
        registry.add("STORAGE_DIR", () -> base.resolve("files").toString());
        registry.add("TEMP_DIR", () -> base.resolve("tmp").toString());
        registry.add("METADATA_DB", () -> base.resolve("meta.db").toString());
        registry.add("ENCRYPTION_ENABLED", () -> "true");
        registry.add("ENCRYPTION_KEY", () -> TEST_KEY);
        registry.add("MAX_FILE_SIZE_MB", () -> "1");
        registry.add("app.storage-dir", () -> base.resolve("files").toString());
        registry.add("app.temp-dir", () -> base.resolve("tmp").toString());
        registry.add("app.metadata-db", () -> base.resolve("meta.db").toString());
        registry.add("app.encryption-key", () -> TEST_KEY);
        registry.add("app.max-file-size-mb", () -> "1");
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + base.resolve("meta.db"));
    }

    @Autowired
    private MockMvc mockMvc;

    private MockMvc mvc() {
        return mockMvc;
    }

    @Test
    void uploadWithoutEncryptionPersistsPlaintextAndHidesStoragePath() throws Exception {
        byte[] payload = "hello world".getBytes();
        MockMultipartFile file = new MockMultipartFile("file", "report.txt", "text/plain", payload);

        MvcResult result = mvc().perform(multipart("/api/v1/files").file(file).param("encrypt", "false"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("report.txt"))
                .andExpect(jsonPath("$.size").value(payload.length))
                .andExpect(jsonPath("$.encrypted").value(false))
                .andExpect(jsonPath("$.storagePath").doesNotExist())
                .andExpect(header().exists("X-Request-Id"))
                .andReturn();

        String id = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        UUID.fromString(id);
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/v1/files/" + id);

        Path stored = tempRoot.resolve("files").resolve(id);
        assertThat(stored).exists();
        assertThat(Files.readAllBytes(stored)).isEqualTo(payload);
    }

    @Test
    void uploadWithEncryptionStoresNonceCiphertextAndTag() throws Exception {
        byte[] payload = "secret-bytes-123".getBytes();
        MockMultipartFile file = new MockMultipartFile("file", "secret.bin", "application/octet-stream", payload);

        MvcResult result = mvc().perform(multipart("/api/v1/files").file(file).param("encrypt", "true"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.encrypted").value(true))
                .andExpect(jsonPath("$.size").value(payload.length))
                .andReturn();

        String id = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        Path stored = tempRoot.resolve("files").resolve(id);
        byte[] onDisk = Files.readAllBytes(stored);
        assertThat(onDisk).isNotEqualTo(payload);
        assertThat(onDisk).hasSize(payload.length + EncryptionService.NONCE_SIZE + EncryptionService.TAG_SIZE);
    }

    @Test
    void uploadMissingFileReturns400() throws Exception {
        mvc().perform(multipart("/api/v1/files").param("encrypt", "false"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.requestId").exists());
    }

    @Test
    void uploadEmptyFilenameReturns400() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "", "text/plain", "x".getBytes());
        mvc().perform(multipart("/api/v1/files").file(file))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void uploadExceedingLimitReturns413() throws Exception {
        byte[] payload = new byte[2 * 1024 * 1024];
        MockMultipartFile file = new MockMultipartFile("file", "big.bin", "application/octet-stream", payload);
        mvc().perform(multipart("/api/v1/files").file(file))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
    }

    @Test
    void uploadWrongContentTypeReturns415() throws Exception {
        mvc().perform(post("/api/v1/files").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void listDeleteAndDownloadRoundTrip() throws Exception {
        MockMultipartFile plain = new MockMultipartFile("file", "a.txt", "text/plain", "aaa".getBytes());
        MockMultipartFile secret = new MockMultipartFile("file", "b.bin", "application/octet-stream", "bbb".getBytes());

        String idPlain = com.jayway.jsonpath.JsonPath.read(
                mvc().perform(multipart("/api/v1/files").file(plain).param("encrypt", "false"))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(),
                "$.id");
        String idEnc = com.jayway.jsonpath.JsonPath.read(
                mvc().perform(multipart("/api/v1/files").file(secret).param("encrypt", "true"))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(),
                "$.id");

        mvc().perform(get("/api/v1/files").param("limit", "20").param("offset", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").isNumber())
                .andExpect(jsonPath("$.limit").value(20))
                .andExpect(jsonPath("$.offset").value(0))
                .andExpect(jsonPath("$.files").isArray());

        MvcResult downloadPlain = mvc().perform(get("/api/v1/files/{id}/content", idPlain))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("a.txt")))
                .andReturn();
        assertThat(downloadPlain.getResponse().getContentAsByteArray()).isEqualTo("aaa".getBytes());

        MvcResult downloadEnc = mvc().perform(get("/api/v1/files/{id}/content", idEnc))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(downloadEnc.getResponse().getContentAsByteArray()).isEqualTo("bbb".getBytes());

        mvc().perform(delete("/api/v1/files/{id}", idPlain)).andExpect(status().isNoContent());
        mvc().perform(get("/api/v1/files/{id}/content", idPlain))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("FILE_NOT_FOUND"));
        mvc().perform(delete("/api/v1/files/{id}", idPlain))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("FILE_NOT_FOUND"));
    }

    @Test
    void invalidFileIdReturns400() throws Exception {
        mvc().perform(delete("/api/v1/files/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void invalidPaginationReturns400() throws Exception {
        mvc().perform(get("/api/v1/files").param("limit", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
        mvc().perform(get("/api/v1/files").param("limit", "101"))
                .andExpect(status().isBadRequest());
        mvc().perform(get("/api/v1/files").param("offset", "-1"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void clientRequestIdIsEchoed() throws Exception {
        mvc().perform(get("/health").header("X-Request-Id", "req-custom-id"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "req-custom-id"));
    }
}
