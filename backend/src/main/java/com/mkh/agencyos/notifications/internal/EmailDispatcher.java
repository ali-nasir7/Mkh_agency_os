package com.mkh.agencyos.notifications.internal;

import com.mkh.agencyos.common.security.SecretBox;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.files.FileStore;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends queued emails every 15 s with exponential backoff; every attempt is persisted (MP §6.L).
 * Failures are recorded with a sanitised root cause, never swallowed.
 */
@Component
class EmailDispatcher {

    private static final Logger log = LoggerFactory.getLogger(EmailDispatcher.class);
    private static final int BATCH = 20;

    private final EmailDeliveryRepository deliveries;
    private final MailTransport transport;
    private final AppProperties props;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final SecretBox box;
    private final FileStore files;

    EmailDispatcher(EmailDeliveryRepository deliveries, MailTransport transport, AppProperties props, JdbcClient jdbc,
                    TransactionTemplate tx, EmailOutboxService outbox, FileStore files) {
        this.deliveries = deliveries; this.transport = transport; this.props = props; this.jdbc = jdbc; this.tx = tx; this.box = outbox.box();
        this.files = files;
    }

    private MailTransport.Attachment attachment(EmailDelivery d) {
        if (d.getAttachmentFileId() == null) return null;
        var f = files.find(d.getAttachmentFileId()).orElseThrow(() -> new MailTransport.MailFailure("Attachment file is missing", null, "MissingAttachment"));
        try (var in = files.open(f.id())) {
            return new MailTransport.Attachment(f.originalFilename(), f.contentType(), in.readAllBytes());
        } catch (java.io.IOException e) {
            throw new MailTransport.MailFailure("Attachment could not be read", null, e.getClass().getName());
        }
    }

    @Scheduled(fixedDelayString = "${app.mail.dispatch-interval:15s}", initialDelayString = "${app.mail.dispatch-initial-delay:10s}")
    void dispatch() {
        tx.executeWithoutResult(s -> deliveries.releaseStuck());
        List<UUID> due = tx.execute(s -> jdbc.sql("""
                UPDATE email_delivery SET status = 'SENDING', updated_at = now()
                WHERE id IN (SELECT id FROM email_delivery
                             WHERE status IN ('PENDING','RETRY_SCHEDULED') AND next_attempt_at <= now()
                             ORDER BY next_attempt_at LIMIT :limit FOR UPDATE SKIP LOCKED)
                RETURNING id
                """).param("limit", BATCH).query(UUID.class).list());
        if (due != null) due.forEach(this::deliver);
    }

    /** Sends one email; also used by the Admin "send now" and test actions. */
    void deliver(UUID id) {
        EmailDelivery d = deliveries.findById(id).orElse(null);
        if (d == null) return;
        Instant started = Instant.now();
        String html = box.open(d.getBodyHtml());
        String text = box.open(d.getBodyText());
        String redactedHtml = EmailTemplates.redact(html, Map.of());
        String redactedText = EmailTemplates.redact(text, Map.of());
        int attemptNo = d.getAttemptCount() + 1;
        if (!props.mail().enabled()) {
            boolean keep = props.mail().captureSecrets() && !props.isProd();
            tx.executeWithoutResult(s -> {
                EmailDelivery fresh = deliveries.findById(id).orElseThrow();
                fresh.captured(Instant.now(), keep, redactedHtml, redactedText);
                attempt(id, attemptNo, started, "CAPTURED", null, null, null);
            });
            return;
        }
        try {
            String messageId = transport.send(new MailTransport.OutgoingMail(d.getToAddress(), props.mail().from(), props.mail().replyTo(), d.getSubject(),
                    html, text, attachment(d)));
            tx.executeWithoutResult(s -> {
                deliveries.findById(id).orElseThrow().sent(Instant.now(), messageId, redactedHtml, redactedText);
                attempt(id, attemptNo, started, "SENT", null, null, null);
            });
        } catch (MailTransport.MailFailure f) {
            log.warn("Email {} attempt {} failed: {} ({})", id, attemptNo, f.getMessage(), f.errorClass());
            tx.executeWithoutResult(s -> {
                deliveries.findById(id).orElseThrow().failed(Instant.now(), f.getMessage(), redactedHtml, redactedText);
                attempt(id, attemptNo, started, "FAILED", f.smtpCode(), f.errorClass(), f.getMessage());
            });
        } catch (RuntimeException e) {
            MailTransport.MailFailure f = SmtpMailTransport.describe(e);
            log.error("Email {} attempt {} failed unexpectedly: {}", id, attemptNo, f.getMessage());
            tx.executeWithoutResult(s -> {
                deliveries.findById(id).orElseThrow().failed(Instant.now(), f.getMessage(), redactedHtml, redactedText);
                attempt(id, attemptNo, started, "FAILED", f.smtpCode(), f.errorClass(), f.getMessage());
            });
        }
    }

    private void attempt(UUID id, int no, Instant started, String outcome, Integer code, String errorClass, String message) {
        jdbc.sql("""
                INSERT INTO email_attempt (delivery_id, attempt_no, started_at, finished_at, outcome, smtp_reply_code, error_class, error_message)
                VALUES (:id, :no, :started, now(), :outcome, :code, :cls, :msg)
                """).param("id", id).param("no", no).param("started", java.sql.Timestamp.from(started)).param("outcome", outcome)
                .param("code", code).param("cls", errorClass).param("msg", message).update();
    }
}
