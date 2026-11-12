package com.mkh.agencyos.analytics.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.finance.FinanceReports;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Dashboards (MP §6.M). The Growth Partner (client) dashboard lives in the portal module (C-33). Every number comes from a query on real records (DASH-05); nothing is cached or
 * estimated except the retainer run-rate, which is labelled as an estimate. Financial blocks are only
 * included for users holding FINANCE_REPORT_VIEW.
 */
@RestController
@RequestMapping("/api/v1/dashboards")
@Transactional(readOnly = true)
class DashboardController {

    record Count(String key, long count) { }
    record Workload(UUID userId, String name, long openTasks, long overdueTasks, long activeProjects) { }
    record Admin(long totalLeads, long newLeadsThisMonth, long activeProjects, long completedProjectsThisMonth, long activeClients,
                 long delayedProjects, long overdueTasks, FinanceReports.Summary financeThisMonth, List<FinanceReports.Month> monthlyRevenue,
                 List<Count> leadFunnel, List<Count> projectStatus, List<FinanceReports.Breakdown> revenueByService, List<Count> leadSources,
                 List<Workload> employeeWorkload, long activePortalAccounts) { }

    record TaskItem(UUID id, String title, UUID projectId, String projectName, String status, String priority, LocalDate dueDate) { }
    record ProjectItem(UUID id, String code, String name, String status, LocalDate expectedDeliveryDate, String role, long openTasks) { }
    record Activity(String entityType, UUID entityId, String type, Map<String, Object> payload, Instant occurredAt) { }
    record Employee(long openTasks, long overdueTasks, long dueThisWeek, List<ProjectItem> projects, List<TaskItem> tasks, List<TaskItem> upcoming,
                    List<TaskItem> overdue, List<Activity> recentActivity) { }


    private final JdbcClient jdbc;
    private final FinanceReports finance;
    private final BusinessClock clock;
    private final tools.jackson.databind.ObjectMapper json;

    DashboardController(JdbcClient jdbc, FinanceReports finance, BusinessClock clock, tools.jackson.databind.ObjectMapper json) {
        this.jdbc = jdbc; this.finance = finance; this.clock = clock; this.json = json;
    }

    @GetMapping("/admin")
    @PreAuthorize(Perm.HAS + Perm.ADMIN_DASHBOARD_VIEW + Perm.END)
    Admin admin() {
        CurrentUser me = CurrentUsers.require();
        LocalDate today = clock.today();
        LocalDate monthStart = today.withDayOfMonth(1);
        boolean money = me.can(Perm.FINANCE_REPORT_VIEW);
        long totalLeads = count("SELECT count(*) FROM lead", Map.of());
        long newLeads = count("SELECT count(*) FROM lead WHERE (created_at AT TIME ZONE 'Asia/Karachi')::date >= :m", Map.of("m", monthStart));
        long activeProjects = count("SELECT count(*) FROM project WHERE status IN ('PLANNING','ACTIVE','ON_HOLD','IN_REVIEW')", Map.of());
        long completed = count("SELECT count(*) FROM project WHERE status = 'COMPLETED' AND actual_completion_date >= :m", Map.of("m", monthStart));
        long activeClients = count("SELECT count(*) FROM client WHERE status = 'ACTIVE'", Map.of());
        long delayed = count("SELECT count(*) FROM project WHERE status IN ('PLANNING','ACTIVE','ON_HOLD','IN_REVIEW') AND expected_delivery_date < :t", Map.of("t", today));
        long overdueTasks = count("SELECT count(*) FROM task WHERE status <> 'DONE' AND due_date < :t", Map.of("t", today));
        List<Count> funnel = counts("""
                SELECT s.status, count(l.id) FROM (VALUES (1,'NEW'),(2,'CONTACTED'),(3,'QUALIFIED'),(4,'PROPOSAL_SENT'),(5,'NEGOTIATION'),(6,'WON'),(7,'LOST')) s(n, status)
                LEFT JOIN lead l ON l.status = s.status GROUP BY s.n, s.status ORDER BY s.n""", Map.of());
        List<Count> projectStatus = counts("""
                SELECT s.status, count(p.id) FROM (VALUES (1,'PLANNING'),(2,'ACTIVE'),(3,'ON_HOLD'),(4,'IN_REVIEW'),(5,'COMPLETED'),(6,'CANCELLED')) s(n, status)
                LEFT JOIN project p ON p.status = s.status GROUP BY s.n, s.status ORDER BY s.n""", Map.of());
        List<Count> sources = counts("""
                SELECT COALESCE(ls.name, 'Not recorded'), count(*) FROM lead l LEFT JOIN lead_source ls ON ls.id = l.lead_source_id
                WHERE (l.created_at AT TIME ZONE 'Asia/Karachi')::date >= :from GROUP BY ls.name ORDER BY count(*) DESC""", Map.of("from", today.minusMonths(12)));
        List<Workload> workload = jdbc.sql("""
                SELECT u.id, u.full_name,
                  (SELECT count(*) FROM task t WHERE t.assignee_id = u.id AND t.status <> 'DONE') AS open_tasks,
                  (SELECT count(*) FROM task t WHERE t.assignee_id = u.id AND t.status <> 'DONE' AND t.due_date < :t) AS overdue,
                  (SELECT count(DISTINCT pm.project_id) FROM project_member pm JOIN project p ON p.id = pm.project_id
                     WHERE pm.user_id = u.id AND p.status IN ('PLANNING','ACTIVE','ON_HOLD','IN_REVIEW')) AS projects
                FROM app_user u WHERE u.role = 'EMPLOYEE' AND u.status = 'ACTIVE' ORDER BY open_tasks DESC, u.full_name LIMIT 20""")
                .param("t", today).query((rs, n) -> new Workload(Db.uuid(rs, "id"), rs.getString("full_name"), rs.getLong("open_tasks"),
                        rs.getLong("overdue"), rs.getLong("projects"))).list();
        long portal = count("SELECT count(*) FROM growth_partner_profile g JOIN app_user u ON u.id = g.user_id WHERE u.status = 'ACTIVE'", Map.of());
        return new Admin(totalLeads, newLeads, activeProjects, completed, activeClients, delayed, overdueTasks,
                money ? finance.summary(monthStart, today) : null, money ? finance.monthly(today, 12) : List.of(), funnel, projectStatus,
                money ? finance.byService(today.minusMonths(11).withDayOfMonth(1), today) : List.of(), sources, workload, portal);
    }

    @GetMapping("/me")
    @PreAuthorize("hasAnyAuthority('" + Perm.WORK_VIEW_OWN + "','" + Perm.PROJECT_MANAGE_ALL + "')")
    Employee employee() {
        UUID me = CurrentUsers.require().id();
        LocalDate today = clock.today();
        String taskSelect = "SELECT t.id, t.title, t.project_id, p.name AS project_name, t.status, t.priority, t.due_date FROM task t JOIN project p ON p.id = t.project_id "
                + "WHERE t.assignee_id = :me AND t.status <> 'DONE' AND p.status NOT IN ('COMPLETED','CANCELLED')";
        List<TaskItem> tasks = tasks(taskSelect + " ORDER BY t.due_date NULLS LAST, CASE t.priority WHEN 'URGENT' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 ELSE 3 END LIMIT 50", me, today);
        List<TaskItem> upcoming = tasks(taskSelect + " AND t.due_date BETWEEN :t AND :t7 ORDER BY t.due_date LIMIT 20", me, today);
        List<TaskItem> overdue = tasks(taskSelect + " AND t.due_date < :t ORDER BY t.due_date LIMIT 50", me, today);
        long open = count("SELECT count(*) FROM task WHERE assignee_id = :me AND status <> 'DONE'", Map.of("me", me));
        long overdueCount = count("SELECT count(*) FROM task WHERE assignee_id = :me AND status <> 'DONE' AND due_date < :t", Map.of("me", me, "t", today));
        long week = count("SELECT count(*) FROM task WHERE assignee_id = :me AND status <> 'DONE' AND due_date BETWEEN :t AND :t7",
                Map.of("me", me, "t", today, "t7", today.plusDays(7)));
        List<ProjectItem> projects = jdbc.sql("""
                SELECT p.id, p.project_code, p.name, p.status, p.expected_delivery_date, pm.project_role,
                  (SELECT count(*) FROM task t WHERE t.project_id = p.id AND t.status <> 'DONE') AS open_tasks
                FROM project_member pm JOIN project p ON p.id = pm.project_id
                WHERE pm.user_id = :me AND p.status IN ('PLANNING','ACTIVE','ON_HOLD','IN_REVIEW') ORDER BY p.expected_delivery_date NULLS LAST, p.name""")
                .param("me", me).query((rs, n) -> new ProjectItem(Db.uuid(rs, "id"), rs.getString("project_code"), rs.getString("name"), rs.getString("status"),
                        Db.date(rs, "expected_delivery_date"), rs.getString("project_role"), rs.getLong("open_tasks"))).list();
        List<Activity> activity = jdbc.sql("""
                SELECT a.entity_type, a.entity_id, a.type, a.payload::text AS payload, a.occurred_at FROM activity_event a
                WHERE a.actor_user_id = :me
                   OR (a.entity_type = 'task' AND a.entity_id IN (SELECT id FROM task WHERE assignee_id = :me))
                   OR (a.entity_type = 'project' AND a.entity_id IN (SELECT project_id FROM project_member WHERE user_id = :me))
                ORDER BY a.occurred_at DESC LIMIT 20""").param("me", me)
                .query((rs, n) -> new Activity(rs.getString("entity_type"), Db.uuid(rs, "entity_id"), rs.getString("type"), payload(rs.getString("payload")),
                        Db.instant(rs, "occurred_at"))).list();
        return new Employee(open, overdueCount, week, projects, tasks, upcoming, overdue, activity);
    }

    private List<TaskItem> tasks(String sql, UUID me, LocalDate today) {
        var spec = jdbc.sql(sql).param("me", me);
        if (sql.contains(":t7")) spec = spec.param("t7", today.plusDays(7));
        if (sql.contains(":t")) spec = spec.param("t", today);
        return spec.query((rs, n) -> new TaskItem(Db.uuid(rs, "id"), rs.getString("title"), Db.uuid(rs, "project_id"), rs.getString("project_name"),
                rs.getString("status"), rs.getString("priority"), Db.date(rs, "due_date"))).list();
    }

    private long count(String sql, Map<String, Object> params) {
        return jdbc.sql(sql).params(params).query(Long.class).single();
    }

    private List<Count> counts(String sql, Map<String, Object> params) {
        return jdbc.sql(sql).params(params).query((rs, n) -> new Count(rs.getString(1), rs.getLong(2))).list();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> payload(String s) {
        try {
            return s == null ? Map.of() : json.readValue(s, Map.class);
        } catch (RuntimeException e) {
            return Map.of();
        }
    }
}
