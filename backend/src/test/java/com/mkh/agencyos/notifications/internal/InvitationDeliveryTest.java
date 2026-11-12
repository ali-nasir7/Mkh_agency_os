package com.mkh.agencyos.notifications.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mkh.agencyos.common.security.SecretBox;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.files.FileStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Invitation emails (employee and Growth Partner) go through the same outbox, dispatcher and SMTP transport as OTP emails.
 * Regression for an invitation row left CAPTURED with a stale "535 Username and Password not accepted" error:
 * two real SMTP failures, then an attempt while app.mail.enabled=false.
 */
class InvitationDeliveryTest {

    private static final String FROM = "sender@agency.test";
    private static final SecretBox BOX = new SecretBox(new byte[32], "email-outbox");

    /** Fails with the given failures in order, then succeeds. Records every message it was asked to send. */
    static final class ScriptedTransport implements MailTransport {
        final List<OutgoingMail> sent = new ArrayList<>();
        final List<MailFailure> failures;
        ScriptedTransport(MailFailure... failures) { this.failures = new ArrayList<>(List.of(failures)); }
        @Override public String send(OutgoingMail mail) {
            sent.add(mail);
            if (!failures.isEmpty()) throw failures.remove(0);
            return "<msg-" + sent.size() + "@smtp>";
        }
    }

    private static final TransactionTemplate DIRECT_TX = new TransactionTemplate() {
        @Override public <T> T execute(TransactionCallback<T> action) { return action.doInTransaction(mock(TransactionStatus.class)); }
    };

    private static EmailDelivery invitation(String template) {
        return new EmailDelivery(template, "person@client.test", "Set up your account", BOX.seal("<a href=\"https://x/accept?token=abc\">Set up</a>"),
                BOX.seal("https://x/accept?token=abc"), true, "app_user", UUID.randomUUID(), "invite:" + UUID.randomUUID(), 5);
    }

    private static EmailDispatcher dispatcher(EmailDelivery d, MailTransport transport, boolean mailEnabled) {
        EmailDeliveryRepository repo = mock(EmailDeliveryRepository.class);
        when(repo.findById(any())).thenReturn(Optional.of(d));
        EmailOutboxService outbox = mock(EmailOutboxService.class);
        when(outbox.box()).thenReturn(BOX);
        AppProperties props = new AppProperties(AppProperties.Env.DEV, "http://localhost:5173", List.of(), null,
                new AppProperties.Mail(mailEnabled, FROM, "", false, 5), null, null);
        return new EmailDispatcher(repo, transport, props, mock(JdbcClient.class, RETURNS_DEEP_STUBS), DIRECT_TX, outbox, mock(FileStore.class));
    }

    private static MailTransport.MailFailure auth535() {
        return new MailTransport.MailFailure("535-5.7.8 Username and Password not accepted", 535, "jakarta.mail.AuthenticationFailedException");
    }

    @Test
    void growthPartnerInvitationIsSentFromTheConfiguredSender() {
        EmailDelivery d = invitation("invitation-growth-partner");
        ScriptedTransport smtp = new ScriptedTransport();
        dispatcher(d, smtp, true).deliver(UUID.randomUUID());

        assertThat(smtp.sent).singleElement().satisfies(m -> {
            assertThat(m.from()).isEqualTo(FROM);
            assertThat(m.to()).isEqualTo("person@client.test");
            assertThat(m.html()).contains("token=abc"); // the real link reaches SMTP
        });
        assertThat(d.getStatus()).isEqualTo(EmailDelivery.Status.SENT);
        assertThat(d.getLastError()).isNull();
        assertThat(BOX.open(d.getBodyHtml())).doesNotContain("token=abc"); // one-time link not kept after sending
    }

    @Test
    void smtpAuthFailureIsRecordedAndRetriedNotFakedAsSent() {
        EmailDelivery d = invitation("invitation-growth-partner");
        ScriptedTransport smtp = new ScriptedTransport(auth535());
        EmailDispatcher dispatcher = dispatcher(d, smtp, true);

        dispatcher.deliver(UUID.randomUUID());
        assertThat(d.getStatus()).isEqualTo(EmailDelivery.Status.RETRY_SCHEDULED);
        assertThat(d.getAttemptCount()).isEqualTo(1);
        assertThat(d.getLastError()).contains("535");

        dispatcher.deliver(UUID.randomUUID()); // credentials fixed: the retry really goes out
        assertThat(smtp.sent).hasSize(2);
        assertThat(d.getStatus()).isEqualTo(EmailDelivery.Status.SENT);
        assertThat(d.getAttemptCount()).isEqualTo(2);
        assertThat(d.getLastError()).isNull();
    }

    @Test
    void repeatedAuthFailuresEndDeadAfterMaxAttempts() {
        EmailDelivery d = invitation("invitation-employee");
        ScriptedTransport smtp = new ScriptedTransport(auth535(), auth535(), auth535(), auth535(), auth535());
        EmailDispatcher dispatcher = dispatcher(d, smtp, true);
        for (int i = 0; i < 5; i++) dispatcher.deliver(UUID.randomUUID());

        assertThat(d.getStatus()).isEqualTo(EmailDelivery.Status.DEAD);
        assertThat(d.getLastError()).contains("535");
        // a dead invitation holds a one-time link: it cannot be replayed, a new link must be issued (reinvite)
        assertThatThrownBy(() -> d.retryNow(Instant.now())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void capturedAfterEarlierSmtpFailuresDoesNotKeepTheStaleError() {
        EmailDelivery d = invitation("invitation-employee");
        ScriptedTransport smtp = new ScriptedTransport(auth535(), auth535());
        EmailDispatcher enabled = dispatcher(d, smtp, true);
        enabled.deliver(UUID.randomUUID());
        enabled.deliver(UUID.randomUUID());
        assertThat(d.getLastError()).contains("535");

        dispatcher(d, smtp, false).deliver(UUID.randomUUID()); // app restarted with app.mail.enabled=false

        assertThat(smtp.sent).hasSize(2); // nothing was sent while mail was disabled
        assertThat(d.getStatus()).isEqualTo(EmailDelivery.Status.CAPTURED);
        assertThat(d.getAttemptCount()).isEqualTo(3);
        assertThat(d.getLastError()).isNull();
        // CAPTURED is final and is not "sent": it cannot be retried or relabelled
        assertThatThrownBy(() -> d.retryNow(Instant.now())).isInstanceOf(IllegalStateException.class);
    }
}
