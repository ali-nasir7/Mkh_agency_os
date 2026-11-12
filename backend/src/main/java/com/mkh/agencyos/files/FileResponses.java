package com.mkh.agencyos.files;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Download responses: always "attachment", never cached publicly, never an internal path (MP §8). */
public final class FileResponses {
    private FileResponses() { }

    public static ResponseEntity<InputStreamResource> attachment(StoredFile file, InputStream content) {
        return attachment(file.originalFilename(), file.contentType(), file.sizeBytes(), content);
    }

    public static ResponseEntity<InputStreamResource> attachment(String filename, String contentType, long size, InputStream content) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(contentType))
                .contentLength(size)
                .body(new InputStreamResource(content));
    }

    public static ResponseEntity<byte[]> bytes(String filename, String contentType, byte[] body) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(contentType))
                .body(body);
    }
}
