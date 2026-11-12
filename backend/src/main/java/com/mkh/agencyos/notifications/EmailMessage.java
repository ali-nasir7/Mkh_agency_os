package com.mkh.agencyos.notifications;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * A transactional email to queue. {@code templateKey} selects
 * {@code templates/email/<key>.html} and {@code .txt}. {@code attachmentFileId} attaches a stored file. {@code containsSecret} marks emails whose
 * model holds a one-time link or code (they are stored redacted, P-23).
 */
public record EmailMessage(String templateKey, String to, Map<String, Object> model, String idempotencyKey,
                           boolean containsSecret, String relatedEntityType, UUID relatedEntityId, UUID attachmentFileId) {
    public EmailMessage {
        Objects.requireNonNull(templateKey);
        Objects.requireNonNull(to);
        Objects.requireNonNull(idempotencyKey);
        model = Map.copyOf(model);
        if (containsSecret && attachmentFileId != null) throw new IllegalArgumentException("Secret emails cannot carry attachments");
    }

    public EmailMessage(String templateKey, String to, Map<String, Object> model, String idempotencyKey,
                        boolean containsSecret, String relatedEntityType, UUID relatedEntityId) {
        this(templateKey, to, model, idempotencyKey, containsSecret, relatedEntityType, relatedEntityId, null);
    }

    /** Same email with a generated PDF (or other stored file) attached. */
    public EmailMessage withAttachment(UUID fileId) {
        return new EmailMessage(templateKey, to, model, idempotencyKey, containsSecret, relatedEntityType, relatedEntityId, fileId);
    }
}
