package com.mkh.agencyos.files;

import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Secure file storage (MP §8): content-detected type allowlist, size limits per category, random
 * storage keys, metadata and ownership. Downloads go through modules that check access first.
 */
public interface FileStore {

    record Upload(String originalFilename, InputStream content, FileCategory category, String ownerEntityType, UUID ownerEntityId) { }

    StoredFile store(Upload upload);

    /** Stores bytes the system generated itself (PDFs). */
    StoredFile storeGenerated(String filename, String contentType, byte[] bytes, FileCategory category, String ownerEntityType, UUID ownerEntityId);

    Optional<StoredFile> find(UUID id);

    List<StoredFile> forOwner(String ownerEntityType, UUID ownerEntityId);

    InputStream open(UUID id);

    /** Soft delete for proofs and receipts, physical delete after 30 days for the rest (docs/01 §6.5). */
    void delete(UUID id);

    /** Shares a document with the owning client's Growth Partner portal, or stops sharing it (C-33). */
    void setClientVisible(UUID id, boolean visible);

    Set<String> allowedTypes(FileCategory category);
}
