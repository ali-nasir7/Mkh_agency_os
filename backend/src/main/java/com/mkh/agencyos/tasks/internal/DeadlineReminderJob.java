package com.mkh.agencyos.tasks.internal;

import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.documents.MoneyText;
import com.mkh.agencyos.notifications.EmailMessage;
import com.mkh.agencyos.notifications.EmailOutbox;
import com.mkh.agencyos.notifications.InAppNotifications;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Daily deadline reminders, Karachi time (MP §6.F/§6.L): open tasks due tomorrow remind their assignee;
 * open projects due in 3 days remind their project manager. One reminder per record and due date.
 */
@Component
class DeadlineReminderJob {

    record Due(UUID id, String title, LocalDate dueDate, UUID userId, String email, String name, String link, String entityType) { }

    private final JdbcClient jdbc;
    private final EmailOutbox email;
    private final InAppNotifications inApp;
    private final BusinessClock clock;

    DeadlineReminderJob(JdbcClient jdbc, EmailOutbox email, InAppNotifications inApp, BusinessClock clock) {
        this.jdbc = jdbc; this.email = email; this.inApp = inApp; this.clock = clock;
    }

    @Scheduled(cron = "0 0 9 * * *", zone = "Asia/Karachi")
    @Transactional
    void remind() {
        LocalDate today = clock.today();
        List<Due> tasks = jdbc.sql("""
                SELECT t.id, t.title, t.due_date, u.id AS uid, u.email, u.full_name, t.project_id FROM task t JOIN app_user u ON u.id = t.assignee_id
                JOIN project p ON p.id = t.project_id
                WHERE t.status <> 'DONE' AND t.due_date = :d AND u.status = 'ACTIVE' AND p.status NOT IN ('COMPLETED','CANCELLED')""")
                .param("d", today.plusDays(1))
                .query((rs, n) -> new Due(Db.uuid(rs, "id"), rs.getString("title"), Db.date(rs, "due_date"), Db.uuid(rs, "uid"), rs.getString("email"),
                        rs.getString("full_name"), "/projects/" + Db.uuid(rs, "project_id") + "/tasks/" + Db.uuid(rs, "id"), "task")).list();
        List<Due> projects = jdbc.sql("""
                SELECT p.id, p.name, p.expected_delivery_date, u.id AS uid, u.email, u.full_name FROM project p JOIN app_user u ON u.id = p.project_manager_id
                WHERE p.status IN ('PLANNING','ACTIVE','ON_HOLD','IN_REVIEW') AND p.expected_delivery_date = :d AND u.status = 'ACTIVE'""")
                .param("d", today.plusDays(3))
                .query((rs, n) -> new Due(Db.uuid(rs, "id"), rs.getString("name"), Db.date(rs, "expected_delivery_date"), Db.uuid(rs, "uid"),
                        rs.getString("email"), rs.getString("full_name"), "/projects/" + Db.uuid(rs, "id"), "project")).list();
        for (Due d : concat(tasks, projects)) {
            email.enqueue(new EmailMessage("deadline-reminder", d.email(), Map.of("name", d.name(), "title", d.title(), "dueDate", MoneyText.date(d.dueDate()),
                    "link", d.link()), "deadline:" + d.entityType() + ":" + d.id() + ":" + d.dueDate(), false, d.entityType(), d.id()));
            inApp.notify(d.userId(), "DEADLINE_SOON", "Due " + MoneyText.date(d.dueDate()) + ": " + d.title(), null, d.link(), d.entityType(), d.id());
        }
    }

    private static List<Due> concat(List<Due> a, List<Due> b) {
        return java.util.stream.Stream.concat(a.stream(), b.stream()).toList();
    }
}
