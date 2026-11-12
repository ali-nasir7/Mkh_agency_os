package com.mkh.agencyos.files;

import java.time.Instant;
import java.util.UUID;

public record StoredFile(UUID id, String originalFilename, String contentType, long sizeBytes, FileCategory category,
                         String ownerEntityType, UUID ownerEntityId, UUID uploadedBy, Instant createdAt, boolean clientVisible) { }
