package com.mkh.agencyos.notifications.internal;

import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/**
 * Branded transactional email templates (MP §6.L, BB p.25): HTML plus plain text, in
 * {@code templates/email/}. Subjects are defined here so they are reviewed with the copy rules
 * (no long dashes, no banned words, BB p.18 and p.24).
 */
@Component
public class EmailTemplates {

    public record Rendered(String subject, String html, String text) { }

    static final Map<String, String> SUBJECTS = Map.ofEntries(
            Map.entry("invitation-employee", "Set up your MKH Agency OS account"),
            Map.entry("invitation-growth-partner", "Your MKH Growth Partner account"),
            Map.entry("password-reset", "Reset your MKH Agency OS password"),
            Map.entry("email-verification", "Verify your email for MKH Agency OS"),
            Map.entry("otp", "Your MKH Agency OS sign-in code"),
            Map.entry("invoice-issued", "Invoice [(${number})] from MKH Digital Solution"),
            Map.entry("payment-recorded", "Payment received for invoice [(${number})]"),
            Map.entry("invoice-overdue", "Invoice [(${number})] is overdue"),
            Map.entry("quotation-sent", "Quotation [(${number})] from MKH Digital Solution"),
            Map.entry("task-assigned", "New task: [(${taskTitle})]"),
            Map.entry("project-status", "[(${projectName})] is now [(${status})]"),
            Map.entry("follow-up-reminder", "Follow-up due: [(${leadName})]"),
            Map.entry("deadline-reminder", "Due soon: [(${title})]"),
            Map.entry("retainer-renewal", "Retainer renewal due: [(${title})]"),
            Map.entry("retainer-drafts", "Retainer invoices ready for review"),
            Map.entry("test", "MKH Agency OS test email"));

    /** Values replaced by this text when a delivered email is stored (one-time links and codes). */
    static final String REDACTED = "[removed after sending]";
    private static final Pattern LINK = Pattern.compile("https?://[^\\s\"'<>]*(token=|/invitation/)[^\\s\"'<>]*");

    private final TemplateEngine html = engine(TemplateMode.HTML, ".html");
    private final TemplateEngine text = engine(TemplateMode.TEXT, ".txt");

    public Rendered render(String key, Map<String, Object> model) {
        String subjectTemplate = SUBJECTS.get(key);
        if (subjectTemplate == null) throw new IllegalArgumentException("Unknown email template " + key);
        Context ctx = new Context(java.util.Locale.ENGLISH, model);
        return new Rendered(inline(subjectTemplate, model), html.process(key, ctx), text.process(key, ctx));
    }

    /** Removes one-time links and the {@code code} value from a rendered body. */
    static String redact(String body, Map<String, Object> model) {
        String out = LINK.matcher(body).replaceAll(REDACTED);
        Object code = model.get("code");
        return code == null ? out : out.replace(code.toString(), REDACTED);
    }

    private static String inline(String template, Map<String, Object> model) {
        String out = template;
        for (var e : model.entrySet()) out = out.replace("[(${" + e.getKey() + "})]", String.valueOf(e.getValue()));
        return out;
    }

    private static TemplateEngine engine(TemplateMode mode, String suffix) {
        ClassLoaderTemplateResolver r = new ClassLoaderTemplateResolver();
        r.setPrefix("templates/email/");
        r.setSuffix(suffix);
        r.setTemplateMode(mode);
        r.setCharacterEncoding("UTF-8");
        r.setCacheable(true);
        // SpringTemplateEngine evaluates expressions with SpEL; the plain TemplateEngine needs OGNL, which is not shipped.
        TemplateEngine e = new SpringTemplateEngine();
        e.setTemplateResolver(r);
        return e;
    }
}
