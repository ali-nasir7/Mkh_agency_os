package com.mkh.agencyos.notifications.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.web.PageResponse;
import com.mkh.agencyos.common.web.Paging;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.notifications.EmailMessage;
import com.mkh.agencyos.notifications.EmailOutbox;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Email delivery history, failures, retry and the safe test email (MP §6.L). */
@RestController
@RequestMapping("/api/v1/email-deliveries")
@PreAuthorize(Perm.HAS + Perm.EMAIL_DELIVERY_MANAGE + Perm.END)
class EmailDeliveryController {

    record DeliveryRow(UUID id, String templateKey, String to, String subject, String status, int attemptCount, int maxAttempts,
                       Instant nextAttemptAt, Instant sentAt, String lastError, Instant createdAt) { }
    record AttemptRow(int attemptNo, Instant startedAt, Instant finishedAt, String outcome, Integer smtpReplyCode, String errorClass, String errorMessage) { }
    record DeliveryDetail(DeliveryRow delivery, String bodyHtml, String bodyText, boolean redacted, List<AttemptRow> attempts) { }
    record TestRequest(@NotBlank @Email String to) { }
    record Summary(long pending, long failedRetrying, long dead, boolean mailEnabled) { }

    private final EmailDeliveryRepository deliveries;
    private final EmailOutbox outbox;
    private final EmailOutboxService outboxService;
    private final EmailDispatcher dispatcher;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final AppProperties props;
    private final org.springframework.transaction.support.TransactionTemplate tx;

    EmailDeliveryController(EmailDeliveryRepository deliveries, EmailOutbox outbox, EmailOutboxService outboxService, EmailDispatcher dispatcher,
                            JdbcClient jdbc, AuditTrail audit, AppProperties props, org.springframework.transaction.support.TransactionTemplate tx) {
        this.deliveries = deliveries; this.outbox = outbox; this.outboxService = outboxService; this.dispatcher = dispatcher;
        this.jdbc = jdbc; this.audit = audit; this.props = props; this.tx = tx;
    }

    @GetMapping
    PageResponse<DeliveryRow> list(@RequestParam(required = false) List<String> status, @RequestParam(required = false) Integer page,
                                   @RequestParam(required = false) Integer size) {
        var pageable = Paging.of(page, size, null, Map.of(), Sort.by(Sort.Direction.DESC, "createdAt"));
        List<EmailDelivery.Status> statuses = status == null || status.isEmpty() ? Arrays.asList(EmailDelivery.Status.values())
                : status.stream().map(EmailDelivery.Status::valueOf).toList();
        return PageResponse.of(deliveries.findByStatusIn(statuses, pageable), EmailDeliveryController::row);
    }

    @GetMapping("/summary")
    Summary summary() {
        return jdbc.sql("""
                SELECT count(*) FILTER (WHERE status IN ('PENDING','SENDING')) AS pending,
                       count(*) FILTER (WHERE status = 'RETRY_SCHEDULED') AS retrying,
                       count(*) FILTER (WHERE status = 'DEAD') AS dead FROM email_delivery
                """).query((rs, n) -> new Summary(rs.getLong(1), rs.getLong(2), rs.getLong(3), props.mail().enabled())).single();
    }

    @GetMapping("/{id}")
    DeliveryDetail detail(@PathVariable UUID id) {
        EmailDelivery d = deliveries.findById(id).orElseThrow(() -> ApiException.notFound("Email"));
        boolean sealed = com.mkh.agencyos.common.security.SecretBox.isSealed(d.getBodyHtml());
        boolean canReveal = sealed && props.mail().captureSecrets() && !props.isProd();
        String html = sealed ? (canReveal ? outboxService.box().open(d.getBodyHtml()) : EmailTemplates.redact(outboxService.box().open(d.getBodyHtml()), Map.of())) : d.getBodyHtml();
        String text = sealed ? (canReveal ? outboxService.box().open(d.getBodyText()) : EmailTemplates.redact(outboxService.box().open(d.getBodyText()), Map.of())) : d.getBodyText();
        List<AttemptRow> attempts = jdbc.sql("SELECT attempt_no, started_at, finished_at, outcome, smtp_reply_code, error_class, error_message FROM email_attempt WHERE delivery_id = :id ORDER BY attempt_no")
                .param("id", id).query((rs, n) -> new AttemptRow(rs.getInt(1), rs.getTimestamp(2).toInstant(),
                        rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant(), rs.getString(4),
                        (Integer) rs.getObject(5), rs.getString(6), rs.getString(7))).list();
        return new DeliveryDetail(row(d), html, text, d.isContainsSecret() && !canReveal, attempts);
    }

    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void retry(@PathVariable UUID id) {
        EmailDelivery d = deliveries.findById(id).orElseThrow(() -> ApiException.notFound("Email"));
        try { d.retryNow(Instant.now()); } catch (IllegalStateException e) { throw ApiException.invalid("NOT_RETRYABLE", e.getMessage()); }
        audit.record("EMAIL_RETRY_REQUESTED", "email_delivery", id);
    }

    @PostMapping("/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void cancel(@PathVariable UUID id) {
        EmailDelivery d = deliveries.findById(id).orElseThrow(() -> ApiException.notFound("Email"));
        try { d.cancel(); } catch (IllegalStateException e) { throw ApiException.invalid("NOT_CANCELLABLE", e.getMessage()); }
        audit.record("EMAIL_CANCELLED", "email_delivery", id);
    }

    /** Queues and immediately attempts a test email (never sent automatically at startup). */
    @PostMapping("/test")
    DeliveryRow test(@Valid @RequestBody TestRequest body) {
        String key = "test:" + UUID.randomUUID();
        UUID id = tx.execute(s -> {
            outbox.enqueue(new EmailMessage("test", body.to(), Map.of("sentAt", Instant.now().toString()), key, false, null, null));
            audit.record("EMAIL_TEST_SENT", "email_delivery", null, null, Map.of("to", body.to()));
            // claimed here so the scheduler cannot pick it up at the same moment
            return jdbc.sql("UPDATE email_delivery SET status = 'SENDING' WHERE idempotency_key = :k RETURNING id").param("k", key).query(UUID.class).single();
        });
        dispatcher.deliver(id);
        return row(deliveries.findById(id).orElseThrow());
    }

    static DeliveryRow row(EmailDelivery d) {
        return new DeliveryRow(d.getId(), d.getTemplateKey(), d.getToAddress(), d.getSubject(), d.getStatus().name(), d.getAttemptCount(),
                d.getMaxAttempts(), d.getNextAttemptAt(), d.getSentAt(), d.getLastError(), d.getCreatedAt());
    }
}
