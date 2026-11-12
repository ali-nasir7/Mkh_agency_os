package com.mkh.agencyos.notifications.internal;

import com.mkh.agencyos.common.security.SecretBox;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.config.JwtKeys;
import com.mkh.agencyos.notifications.EmailMessage;
import com.mkh.agencyos.notifications.EmailOutbox;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Renders and stores an email in the caller's transaction (outbox). Emails holding one-time links or
 * codes are stored encrypted until sent, then redacted (C-17, P-23).
 */
@Service
class EmailOutboxService implements EmailOutbox {

    private final EmailDeliveryRepository deliveries;
    private final EmailTemplates templates;
    private final AppProperties props;
    private final SecretBox box;

    EmailOutboxService(EmailDeliveryRepository deliveries, EmailTemplates templates, AppProperties props) {
        this.deliveries = deliveries;
        this.templates = templates;
        this.props = props;
        this.box = new SecretBox(JwtKeys.signingKey(props).getEncoded(), "email-outbox");
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(EmailMessage m) {
        if (deliveries.existsByIdempotencyKey(m.idempotencyKey())) return;
        java.util.Map<String, Object> model = new java.util.HashMap<>(m.model());
        if (model.get("link") instanceof String link && link.startsWith("/")) model.put("link", props.baseUrl() + link);
        EmailTemplates.Rendered r = templates.render(m.templateKey(), model);
        String html = m.containsSecret() ? box.seal(r.html()) : r.html();
        String text = m.containsSecret() ? box.seal(r.text()) : r.text();
        deliveries.save(new EmailDelivery(m.templateKey(), m.to(), r.subject(), html, text, m.containsSecret(),
                m.relatedEntityType(), m.relatedEntityId(), m.idempotencyKey(), Math.max(1, props.mail().maxAttempts())).attach(m.attachmentFileId()));
    }

    SecretBox box() { return box; }
}
