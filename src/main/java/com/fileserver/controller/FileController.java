package com.fileserver.controller;

import com.fileserver.api.FileListResponse;
import com.fileserver.api.FileMetadataResponse;
import com.fileserver.error.AppException;
import com.fileserver.error.ErrorCode;
import com.fileserver.model.FileMetadata;
import com.fileserver.service.FileService;
import com.fileserver.web.DeletingFileSystemResource;
import com.fileserver.web.RequestSupport;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST mapping for the four OpenAPI File operations.
 *
 * <p>Controllers only parse HTTP input and map HTTP output. Business rules live
 * in {@link FileService}.
 */
@RestController
public class FileController {

    private final FileService fileService;

    public FileController(FileService fileService) {
        this.fileService = fileService;
    }

    @GetMapping("/")
    public ResponseEntity<?> root() {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        """
                        {"service":"File Upload and Storage Server","status":"ok",\
                        "endpoints":{"upload":"POST /api/v1/files","list":"GET /api/v1/files",\
                        "delete":"DELETE /api/v1/files/{fileId}",\
                        "download":"GET /api/v1/files/{fileId}/content"}}
                        """);
    }

    @GetMapping("/health")
    public ResponseEntity<String> health() {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body("{\"status\":\"ok\"}");
    }

    /**
     * POST /api/v1/files — upload a single file (OpenAPI {@code uploadFile}).
     */
    @PostMapping(path = "/api/v1/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<FileMetadataResponse> uploadFile(
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "encrypt", required = false) String encryptRaw) {
        if (file == null) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Missing required file parameter.", 400);
        }
        boolean encrypt = RequestSupport.parseEncryptFlag(encryptRaw);
        FileMetadata metadata = fileService.upload(file, encrypt);
        FileMetadataResponse body = metadata.toApi();
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.LOCATION, "/api/v1/files/" + metadata.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    /**
     * GET /api/v1/files — paginated metadata (OpenAPI {@code listFiles}).
     */
    @GetMapping("/api/v1/files")
    public FileListResponse listFiles(
            @RequestParam(value = "limit", required = false) String limit,
            @RequestParam(value = "offset", required = false) String offset) {
        return fileService.listFiles(RequestSupport.parseLimit(limit), RequestSupport.parseOffset(offset));
    }

    /**
     * DELETE /api/v1/files/{fileId} — OpenAPI {@code deleteFile}.
     */
    @DeleteMapping("/api/v1/files/{fileId}")
    public ResponseEntity<Void> deleteFile(@PathVariable("fileId") String fileId) {
        fileService.deleteFile(RequestSupport.parseFileId(fileId));
        return ResponseEntity.noContent().build();
    }

    /**
     * GET /api/v1/files/{fileId}/content — OpenAPI {@code downloadFile}.
     *
     * <p>Unencrypted files are streamed from disk. Encrypted files are decrypted
     * to a temp file (tag verified) then streamed with the original filename in
     * {@code Content-Disposition}.
     */
    @GetMapping("/api/v1/files/{fileId}/content")
    public ResponseEntity<Resource> downloadFile(@PathVariable("fileId") String fileId) {
        FileService.FileDownload download = fileService.getDownload(RequestSupport.parseFileId(fileId));
        FileMetadata metadata = download.metadata();
        Resource body = download.deleteAfterSend()
                ? new DeletingFileSystemResource(download.path())
                : new FileSystemResource(download.path());

        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(metadata.getContentType());
        } catch (Exception ex) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }

        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(metadata.getOriginalFilename(), StandardCharsets.UTF_8)
                .build();

        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentLength(metadata.getSizeBytes())
                .body(body);
    }
}
