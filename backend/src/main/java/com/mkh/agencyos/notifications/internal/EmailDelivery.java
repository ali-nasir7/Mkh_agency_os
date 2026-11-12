package com.mkh.agencyos.notifications.internal;

import com.mkh.agencyos.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "email_delivery")
public class EmailDelivery extends AuditedEntity {

    public enum Status { PENDING, SENDING, SENT, RETRY_SCHEDULED, DEAD, CAPTURED, CANCELLED }

    /** Retry delays after attempt 1, 2, 3, 4 (docs/01 §6.4). The 5th failure is final. */
    static final List<Duration> BACKOFF = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(25), Duration.ofHours(2), Duration.ofHours(10));

    @Column(name = "template_key", nullable = false) private String templateKey;
    @Column(name = "to_address", nullable = false, columnDefinition = "citext") private String toAddress;
    @Column(name = "cc_addresses", columnDefinition = "text") private String ccAddresses;
    @Column(nullable = false) private String subject;
    @Column(name = "body_html", nullable = false, columnDefinition = "text") private String bodyHtml;
    @Column(name = "body_text", nullable = false, columnDefinition = "text") private String bodyText;
    @Column(name = "contains_secret", nullable = false) private boolean containsSecret;
    @Column(name = "related_entity_type") private String relatedEntityType;
    @Column(name = "related_entity_id") private UUID relatedEntityId;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status = Status.PENDING;
    @Column(name = "attempt_count", nullable = false) private int attemptCount;
    @Column(name = "max_attempts", nullable = false) private int maxAttempts = 5;
    @Column(name = "next_attempt_at", nullable = false) private Instant nextAttemptAt = Instant.now();
    @Column(name = "last_error") private String lastError;
    @Column(name = "sent_at") private Instant sentAt;
    @Column(name = "provider_message_id") private String providerMessageId;
    @Column(name = "idempotency_key", nullable = false) private String idempotencyKey;
    @Column(name = "attachment_file_id") private UUID attachmentFileId;

    protected EmailDelivery() { }

    EmailDelivery(String templateKey, String to, String subject, String html, String text, boolean secret, String relatedType,
                  UUID relatedId, String idempotencyKey, int maxAttempts) {
        this.templateKey = templateKey; this.toAddress = to; this.subject = subject; this.bodyHtml = html; this.bodyText = text;
        this.containsSecret = secret; this.relatedEntityType = relatedType; this.relatedEntityId = relatedId;
        this.idempotencyKey = idempotencyKey; this.maxAttempts = maxAttempts;
    }

    EmailDelivery attach(UUID fileId) { this.attachmentFileId = fileId; return this; }

    UUID getAttachmentFileId() { return attachmentFileId; }

    void sent(Instant now, String messageId, String redactedHtml, String redactedText) {
        status = Status.SENT; sentAt = now; providerMessageId = messageId; lastError = null; attemptCount++;
        if (containsSecret) { bodyHtml = redactedHtml; bodyText = redactedText; }
    }

    void captured(Instant now, boolean keepSecret, String redactedHtml, String redactedText) {
        // CAPTURED = stored only (app.mail.enabled=false), never sent. Earlier SMTP failures stay in email_attempt;
        // keeping them in last_error would read as "captured because SMTP failed", which is not what happened.
        status = Status.CAPTURED; attemptCount++; sentAt = now; lastError = null;
        if (containsSecret && !keepSecret) { bodyHtml = redactedHtml; bodyText = redactedText; }
    }

    void failed(Instant now, String error, String redactedHtml, String redactedText) {
        attemptCount++;
        lastError = error;
        if (attemptCount >= maxAttempts) {
            status = Status.DEAD;
            if (containsSecret) { bodyHtml = redactedHtml; bodyText = redactedText; }
        } else {
            status = Status.RETRY_SCHEDULED;
            nextAttemptAt = now.plus(BACKOFF.get(Math.min(attemptCount - 1, BACKOFF.size() - 1)));
        }
    }

    void retryNow(Instant now) {
        if (status != Status.DEAD && status != Status.RETRY_SCHEDULED) throw new IllegalStateException("Only failed emails can be retried");
        if (containsSecret && status == Status.DEAD) throw new IllegalStateException("This email contained a one-time link; send a new one instead");
        status = Status.RETRY_SCHEDULED; nextAttemptAt = now; maxAttempts = Math.max(maxAttempts, attemptCount + 1);
    }

    void cancel() {
        if (status == Status.SENT || status == Status.CAPTURED) throw new IllegalStateException("Already delivered");
        status = Status.CANCELLED;
    }

    public String getTemplateKey() { return templateKey; }
    public String getToAddress() { return toAddress; }
    public String getSubject() { return subject; }
    public String getBodyHtml() { return bodyHtml; }
    public String getBodyText() { return bodyText; }
    public boolean isContainsSecret() { return containsSecret; }
    public Status getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public int getMaxAttempts() { return maxAttempts; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public String getLastError() { return lastError; }
    public Instant getSentAt() { return sentAt; }
    public String getRelatedEntityType() { return relatedEntityType; }
    public UUID getRelatedEntityId() { return relatedEntityId; }
}
