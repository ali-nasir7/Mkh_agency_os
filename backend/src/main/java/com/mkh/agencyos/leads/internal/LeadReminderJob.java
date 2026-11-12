package com.mkh.agencyos.leads.internal;

import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.notifications.EmailMessage;
import com.mkh.agencyos.notifications.EmailOutbox;
import com.mkh.agencyos.notifications.InAppNotifications;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

/**
 * Follow-up reminders (MP §6.D). Every 15 minutes: open leads whose follow-up time has come and that
 * were not reminded for this follow-up time yet notify the assigned employee (in-app and email).
 * The idempotency key includes the follow-up time, so rescheduling a follow-up reminds again.
 */
@Component
class LeadReminderJob {

    private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm").withZone(ZoneId.of("Asia/Karachi"));

    private final JdbcClient jdbc;
    private final EmailOutbox email;
    private final InAppNotifications inApp;

    LeadReminderJob(JdbcClient jdbc, EmailOutbox email, InAppNotifications inApp) { this.jdbc = jdbc; this.email = email; this.inApp = inApp; }

    @Scheduled(fixedDelayString = "${app.jobs.follow-up-interval:15m}", initialDelayString = "${app.jobs.follow-up-initial-delay:2m}")
    @Transactional
    void remind() {
        record Due(UUID leadId, String leadName, Instant followUpAt, UUID userId, String userEmail, String userName) { }
        List<Due> due = jdbc.sql("""
                SELECT l.id, l.name, l.follow_up_at, u.id AS uid, u.email, u.full_name FROM lead l JOIN app_user u ON u.id = l.assigned_employee_id
                WHERE l.follow_up_at <= now() AND l.follow_up_at > now() - interval '7 days' AND l.status NOT IN ('WON','LOST') AND u.status = 'ACTIVE'
                  AND NOT EXISTS (SELECT 1 FROM email_delivery d WHERE d.idempotency_key = 'follow-up:' || l.id || ':' || extract(epoch FROM l.follow_up_at)::bigint)
                LIMIT 200""")
                .query((rs, n) -> new Due(Db.uuid(rs, "id"), rs.getString("name"), Db.instant(rs, "follow_up_at"), Db.uuid(rs, "uid"),
                        rs.getString("email"), rs.getString("full_name"))).list();
        for (Due d : due) {
            String key = "follow-up:" + d.leadId() + ":" + d.followUpAt().getEpochSecond();
            email.enqueue(new EmailMessage("follow-up-reminder", d.userEmail(), Map.of("name", d.userName(), "leadName", d.leadName(),
                    "dueAt", SHOWN.format(d.followUpAt()), "link", "/leads/" + d.leadId()), key, false, "lead", d.leadId()));
            inApp.notify(d.userId(), "FOLLOW_UP_DUE", "Follow-up due: " + d.leadName(), "Scheduled for " + SHOWN.format(d.followUpAt()),
                    "/leads/" + d.leadId(), "lead", d.leadId());
        }
    }
}
