package com.mkh.agencyos.notifications.internal;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/** Spring Mail over SMTP (Gmail: port 587, auth, STARTTLS, configured in application.yml). */
@Component
class SmtpMailTransport implements MailTransport {

    private static final Pattern SMTP_CODE = Pattern.compile("\\b([45]\\d\\d)\\b");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w.-]+");

    private final JavaMailSender sender;

    SmtpMailTransport(JavaMailSender sender) { this.sender = sender; }

    @Override
    public String send(OutgoingMail mail) {
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper h = new MimeMessageHelper(message, true, "UTF-8");
            h.setTo(mail.to());
            h.setFrom(mail.from());
            if (mail.replyTo() != null && !mail.replyTo().isBlank()) h.setReplyTo(mail.replyTo());
            h.setSubject(mail.subject());
            h.setText(mail.text(), mail.html());
            if (mail.attachment() != null) {
                h.addAttachment(mail.attachment().filename(), new org.springframework.core.io.ByteArrayResource(mail.attachment().content()),
                        mail.attachment().contentType());
            }
            sender.send(message);
            return message.getMessageID();
        } catch (MailException | MessagingException e) {
            throw describe(e);
        }
    }

    /** Root cause without credentials or addresses (MP §6.L "safe error logging"). */
    static MailFailure describe(Exception e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String msg = root.getMessage() == null ? root.getClass().getSimpleName() : root.getMessage();
        msg = EMAIL.matcher(msg).replaceAll("[address]").replaceAll("(?i)(password|auth\\w*)\\s*[=:]\\s*\\S+", "$1=[hidden]");
        Matcher m = SMTP_CODE.matcher(msg);
        Integer code = m.find() ? Integer.valueOf(m.group(1)) : null;
        return new MailFailure(msg.length() > 480 ? msg.substring(0, 480) : msg, code, root.getClass().getName());
    }
}
