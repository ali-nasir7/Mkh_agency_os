package com.mkh.agencyos.notifications.internal;

/** Provider abstraction (MP §6.L): Gmail SMTP today, another provider later. */
public interface MailTransport {

    record Attachment(String filename, String contentType, byte[] content) { }

    record OutgoingMail(String to, String from, String replyTo, String subject, String html, String text, Attachment attachment) { }

    /** Sends and returns the provider message id. Throws {@link MailFailure} with a safe description. */
    String send(OutgoingMail mail);

    final class MailFailure extends RuntimeException {
        private final Integer smtpCode;
        private final String errorClass;

        public MailFailure(String safeMessage, Integer smtpCode, String errorClass) {
            super(safeMessage);
            this.smtpCode = smtpCode;
            this.errorClass = errorClass;
        }

        public Integer smtpCode() { return smtpCode; }
        public String errorClass() { return errorClass; }
    }
}
