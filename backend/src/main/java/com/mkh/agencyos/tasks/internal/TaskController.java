package com.mkh.agencyos.tasks.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.common.web.PageResponse;
import com.mkh.agencyos.files.FileCategory;
import com.mkh.agencyos.files.FileResponses;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.files.StoredFile;
import com.mkh.agencyos.notifications.EmailMessage;
import com.mkh.agencyos.notifications.EmailOutbox;
import com.mkh.agencyos.notifications.InAppNotifications;
import com.mkh.agencyos.projects.ProjectsApi;
import com.mkh.agencyos.users.UserDirectory;
import com.mkh.agencyos.users.UserSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Tasks (MP §6.G). Managers (TASK_MANAGE_ALL or project MANAGER) create and assign; assignees update their own
 * tasks (TASK_UPDATE_OWN); other members can view and comment.
 */
@RestController
@RequestMapping("/api/v1/tasks")
class TaskController {

    record TaskRow(UUID id, UUID projectId, String projectName, UUID milestoneId, String milestoneTitle, String title, UUID assigneeId, String assignee,
                   String priority, String status, LocalDate dueDate, boolean overdue, String blockedReason, Instant completedAt, String createdBy,
                   Instant createdAt, long comments, long openDependencies, int version, boolean clientVisible) { }
    record Comment(UUID id, String author, String body, Instant createdAt) { }
    record History(String fromStatus, String toStatus, String changedBy, Instant changedAt) { }
    record Dependency(UUID taskId, String title, String status) { }
    record TaskDetail(TaskRow task, String description, boolean canManage, boolean canUpdate, List<Comment> comments, List<History> history,
                      List<Dependency> dependsOn, List<Dependency> blocks, List<StoredFile> attachments) { }
    record TaskWrite(@NotNull UUID projectId, UUID milestoneId, @NotBlank @Size(max = 200) String title, @Size(max = 10000) String description,
                     UUID assigneeId, @Pattern(regexp = "LOW|MEDIUM|HIGH|URGENT") String priority, LocalDate dueDate, Integer version,
                     Boolean clientVisible) { }
    record BoardColumn(String status, long total, List<TaskRow> tasks) { }
    record StatusChange(@NotNull @Pattern(regexp = "TODO|IN_PROGRESS|IN_REVIEW|DONE|BLOCKED") String status, @Size(max = 300) String blockedReason, int version) { }
    record CommentWrite(@NotBlank @Size(max = 10000) String body) { }
    record DependencyWrite(@NotNull UUID dependsOnTaskId) { }

    static final Map<String, String> SORTS = Map.of("dueDate", "t.due_date", "createdAt", "t.created_at", "priority",
            "CASE t.priority WHEN 'URGENT' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 ELSE 3 END", "status", "t.status", "title", "t.title");

    static final String SELECT = """
            SELECT t.*, p.name AS project_name, m.title AS milestone_title, a.full_name AS assignee_name, c.full_name AS creator_name,
              (SELECT count(*) FROM task_comment tc WHERE tc.task_id = t.id) AS comment_count,
              (SELECT count(*) FROM task_dependency d JOIN task dt ON dt.id = d.depends_on_task_id WHERE d.task_id = t.id AND dt.status <> 'DONE') AS open_deps
            FROM task t JOIN project p ON p.id = t.project_id LEFT JOIN milestone m ON m.id = t.milestone_id
            LEFT JOIN app_user a ON a.id = t.assignee_id JOIN app_user c ON c.id = t.created_by
            """;

    private final JdbcClient jdbc;
    private final ProjectsApi projects;
    private final UserDirectory users;
    private final FileStore files;
    private final AuditTrail audit;
    private final EmailOutbox email;
    private final InAppNotifications notifications;
    private final BusinessClock clock;

    TaskController(JdbcClient jdbc, ProjectsApi projects, UserDirectory users, FileStore files, AuditTrail audit, EmailOutbox email,
                   InAppNotifications notifications, BusinessClock clock) {
        this.jdbc = jdbc; this.projects = projects; this.users = users; this.files = files; this.audit = audit; this.email = email;
        this.notifications = notifications; this.clock = clock;
    }

    @GetMapping
    PageResponse<TaskRow> list(@RequestParam(required = false) String q, @RequestParam(required = false) List<String> status,
                               @RequestParam(required = false) UUID projectId, @RequestParam(required = false) UUID assigneeId,
                               @RequestParam(defaultValue = "false") boolean mine, @RequestParam(required = false) String priority,
                               @RequestParam(required = false) Boolean overdue, @RequestParam(required = false) LocalDate dueFrom,
                               @RequestParam(required = false) LocalDate dueTo, @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "50") int size, @RequestParam(defaultValue = "dueDate,asc") String sort) {
        CurrentUser me = CurrentUsers.require();
        boolean all = me.can(Perm.TASK_MANAGE_ALL);
        if (!all && !me.can(Perm.WORK_VIEW_OWN)) throw ApiException.forbidden();
        int s = Math.clamp(size, 1, 200);
        String[] sp = sort.split(",");
        String order = SORTS.get(sp[0]);
        if (order == null) throw ApiException.field("sort", "Sorting by '" + sp[0] + "' is not supported.");
        order += (sp.length > 1 && sp[1].equalsIgnoreCase("desc") ? " DESC NULLS LAST" : " ASC NULLS LAST") + ", t.sort_order, t.id";
        StringBuilder w = new StringBuilder(" WHERE (CAST(:q AS text) IS NULL OR t.title ILIKE :q)");
        if (status != null && !status.isEmpty()) w.append(" AND t.status IN (:status)");
        w.append(" AND (CAST(:project AS uuid) IS NULL OR t.project_id = :project) AND (CAST(:assignee AS uuid) IS NULL OR t.assignee_id = :assignee)");
        w.append(" AND (CAST(:prio AS text) IS NULL OR t.priority = :prio) AND (CAST(:from AS date) IS NULL OR t.due_date >= :from) AND (CAST(:to AS date) IS NULL OR t.due_date <= :to)");
        if (mine) w.append(" AND t.assignee_id = :me");
        if (Boolean.TRUE.equals(overdue)) w.append(" AND t.status <> 'DONE' AND t.due_date < :today");
        if (!all) w.append(" AND (t.assignee_id = :me OR t.project_id IN (SELECT project_id FROM project_member WHERE user_id = :me))");
        LocalDate today = clock.today();
        var count = bind(jdbc.sql("SELECT count(*) FROM task t" + w), q, status, projectId, assigneeId, priority, dueFrom, dueTo, me, today);
        long total = count.query(Long.class).single();
        List<TaskRow> rows = bind(jdbc.sql(SELECT + w + " ORDER BY " + order + " LIMIT :lim OFFSET :off"), q, status, projectId, assigneeId, priority,
                dueFrom, dueTo, me, today).param("lim", s).param("off", (long) page * s).query((rs, n) -> row(rs, today)).list();
        return new PageResponse<>(rows, page, s, total, (int) Math.ceil(total / (double) s));
    }

    private static JdbcClient.StatementSpec bind(JdbcClient.StatementSpec spec, String q, List<String> status, UUID projectId, UUID assigneeId,
                                                 String priority, LocalDate from, LocalDate to, CurrentUser me, LocalDate today) {
        spec = spec.param("q", Db.like(q)).param("project", projectId).param("assignee", assigneeId).param("prio", priority).param("from", from)
                .param("to", to).param("me", me.id()).param("today", today);
        return status != null && !status.isEmpty() ? spec.param("status", status) : spec;
    }

    static final List<String> BOARD_COLUMNS = List.of("TODO", "IN_PROGRESS", "IN_REVIEW", "BLOCKED", "DONE");

    /**
     * Kanban board: one column per status, same visibility rules as the list. DONE shows only the last 30 days so the board stays usable.
     * Cards move with POST /{id}/status (optimistic version), so a drag is authorised exactly like a status change.
     */
    @GetMapping("/board")
    List<BoardColumn> board(@RequestParam(required = false) UUID projectId, @RequestParam(required = false) UUID assigneeId,
                            @RequestParam(defaultValue = "false") boolean mine, @RequestParam(required = false) String q) {
        CurrentUser me = CurrentUsers.require();
        boolean all = me.can(Perm.TASK_MANAGE_ALL);
        if (!all && !me.can(Perm.WORK_VIEW_OWN)) throw ApiException.forbidden();
        StringBuilder w = new StringBuilder(" WHERE t.status = :st AND (CAST(:q AS text) IS NULL OR t.title ILIKE :q)");
        w.append(" AND (CAST(:project AS uuid) IS NULL OR t.project_id = :project) AND (CAST(:assignee AS uuid) IS NULL OR t.assignee_id = :assignee)");
        w.append(" AND (t.status <> 'DONE' OR t.completed_at >= now() - interval '30 days')");
        if (mine) w.append(" AND t.assignee_id = :me");
        if (!all) w.append(" AND (t.assignee_id = :me OR t.project_id IN (SELECT project_id FROM project_member WHERE user_id = :me))");
        LocalDate today = clock.today();
        List<BoardColumn> columns = new ArrayList<>();
        for (String st : BOARD_COLUMNS) {
            long total = bind(jdbc.sql("SELECT count(*) FROM task t" + w), q, null, projectId, assigneeId, null, null, null, me, today)
                    .param("st", st).query(Long.class).single();
            List<TaskRow> rows = bind(jdbc.sql(SELECT + w + " ORDER BY t.sort_order, t.due_date ASC NULLS LAST, t.id LIMIT 100"), q, null, projectId,
                    assigneeId, null, null, null, me, today).param("st", st).query((rs, n) -> row(rs, today)).list();
            columns.add(new BoardColumn(st, total, rows));
        }
        return columns;
    }

    @GetMapping("/{id}")
    TaskDetail detail(@PathVariable UUID id) {
        CurrentUser me = CurrentUsers.require();
        LocalDate today = clock.today();
        var t = jdbc.sql(SELECT + " WHERE t.id = :id").param("id", id).query((rs, n) -> Map.entry(row(rs, today), String.valueOf(rs.getString("description")))).optional()
                .orElseThrow(() -> ApiException.notFound("Task"));
        TaskRow task = t.getKey();
        if (!canView(task, me)) throw ApiException.notFound("Task");
        List<Comment> comments = jdbc.sql("SELECT c.id, u.full_name, c.body, c.created_at FROM task_comment c JOIN app_user u ON u.id = c.author_id WHERE c.task_id = :id ORDER BY c.created_at")
                .param("id", id).query((rs, n) -> new Comment(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant())).list();
        List<History> history = jdbc.sql("""
                SELECT h.from_status, h.to_status, u.full_name, h.changed_at FROM task_status_history h LEFT JOIN app_user u ON u.id = h.changed_by
                WHERE h.task_id = :id ORDER BY h.changed_at DESC""").param("id", id)
                .query((rs, n) -> new History(rs.getString(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant())).list();
        List<Dependency> dependsOn = jdbc.sql("SELECT x.id, x.title, x.status FROM task_dependency d JOIN task x ON x.id = d.depends_on_task_id WHERE d.task_id = :id")
                .param("id", id).query((rs, n) -> new Dependency(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3))).list();
        List<Dependency> blocks = jdbc.sql("SELECT x.id, x.title, x.status FROM task_dependency d JOIN task x ON x.id = d.task_id WHERE d.depends_on_task_id = :id")
                .param("id", id).query((rs, n) -> new Dependency(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3))).list();
        String desc = "null".equals(t.getValue()) ? null : t.getValue();
        return new TaskDetail(task, desc, projects.canManage(task.projectId(), me) || me.can(Perm.TASK_MANAGE_ALL), canUpdate(task, me), comments, history,
                dependsOn, blocks, files.forOwner("task", id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    TaskDetail create(@Valid @RequestBody TaskWrite b) {
        CurrentUser me = CurrentUsers.require();
        requireManage(b.projectId(), me);
        UserSummary assignee = b.assigneeId() == null ? null : requireAssignable(b.projectId(), b.assigneeId());
        UUID id = Ids.newId();
        jdbc.sql("""
                INSERT INTO task (id, project_id, milestone_id, title, description, assignee_id, priority, due_date, created_by, client_visible)
                VALUES (:id, :p, :m, :title, :desc, :a, :prio, :due, :by, :cv)""")
                .param("id", id).param("p", b.projectId()).param("m", b.milestoneId()).param("title", b.title().trim()).param("desc", b.description())
                .param("a", b.assigneeId()).param("prio", b.priority() == null ? "MEDIUM" : b.priority()).param("due", b.dueDate()).param("by", me.id())
                .param("cv", Boolean.TRUE.equals(b.clientVisible())).update();
        history(id, null, "TODO", me.id());
        audit.activity("task", id, "CREATED", Map.of("title", b.title()));
        if (assignee != null && !assignee.id().equals(me.id())) notifyAssignee(id, assignee, b.title(), b.projectId(), b.dueDate());
        return detail(id);
    }

    @PutMapping("/{id}")
    @Transactional
    TaskDetail update(@PathVariable UUID id, @Valid @RequestBody TaskWrite b) {
        CurrentUser me = CurrentUsers.require();
        TaskRow current = load(id);
        requireManage(current.projectId(), me);
        if (!current.projectId().equals(b.projectId())) throw ApiException.field("projectId", "A task cannot move to another project.");
        UserSummary assignee = b.assigneeId() == null || b.assigneeId().equals(current.assigneeId()) ? null : requireAssignable(b.projectId(), b.assigneeId());
        Db.requireUpdated(jdbc.sql("""
                UPDATE task SET milestone_id = :m, title = :title, description = :desc, assignee_id = :a, priority = COALESCE(:prio, priority), due_date = :due,
                  client_visible = COALESCE(:cv, client_visible), version = version + 1 WHERE id = :id AND version = :v""")
                .param("m", b.milestoneId()).param("title", b.title().trim()).param("desc", b.description()).param("a", b.assigneeId())
                .param("prio", b.priority()).param("due", b.dueDate()).param("cv", b.clientVisible()).param("id", id).param("v", b.version() == null ? current.version() : b.version()).update());
        if (assignee != null) {
            audit.activity("task", id, "ASSIGNED", Map.of("to", assignee.fullName()));
            if (!assignee.id().equals(me.id())) notifyAssignee(id, assignee, b.title(), b.projectId(), b.dueDate());
        }
        return detail(id);
    }

    @PostMapping("/{id}/status")
    @Transactional
    TaskDetail status(@PathVariable UUID id, @Valid @RequestBody StatusChange b) {
        CurrentUser me = CurrentUsers.require();
        TaskRow t = load(id);
        if (!canUpdate(t, me)) throw ApiException.forbidden();
        if (t.status().equals(b.status())) return detail(id);
        if (b.status().equals("BLOCKED") && (b.blockedReason() == null || b.blockedReason().isBlank())) throw ApiException.field("blockedReason", "Say what is blocking the task.");
        if (b.status().equals("DONE") && t.openDependencies() > 0) throw ApiException.invalid("DEPENDENCIES_OPEN", "Finish the tasks this one depends on first.");
        Db.requireUpdated(jdbc.sql("""
                UPDATE task SET status = :s, blocked_reason = CASE WHEN :s = 'BLOCKED' THEN :br END,
                  completed_at = CASE WHEN :s = 'DONE' THEN now() END, version = version + 1 WHERE id = :id AND version = :v""")
                .param("s", b.status()).param("br", b.blockedReason()).param("id", id).param("v", b.version()).update());
        history(id, t.status(), b.status(), me.id());
        audit.activity("task", id, "STATUS_CHANGED", Map.of("from", t.status(), "to", b.status()));
        if (b.status().equals("IN_REVIEW") || b.status().equals("BLOCKED")) {
            projects.find(t.projectId()).map(ProjectsApi.ProjectRef::projectManagerId).filter(pm -> !pm.equals(me.id())).ifPresent(pm ->
                    notifications.notify(pm, "TASK_" + b.status(), t.title() + (b.status().equals("BLOCKED") ? " is blocked" : " is ready for review"),
                            b.blockedReason(), "/tasks/" + id, "task", id));
        }
        return detail(id);
    }

    @PostMapping("/{id}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void comment(@PathVariable UUID id, @Valid @RequestBody CommentWrite b) {
        CurrentUser me = CurrentUsers.require();
        TaskRow t = load(id);
        if (!canView(t, me)) throw ApiException.notFound("Task");
        jdbc.sql("INSERT INTO task_comment (id, task_id, author_id, body) VALUES (:id, :t, :a, :b)")
                .param("id", Ids.newId()).param("t", id).param("a", me.id()).param("b", b.body().trim()).update();
        if (t.assigneeId() != null && !t.assigneeId().equals(me.id())) {
            notifications.notify(t.assigneeId(), "TASK_COMMENT", "New comment on " + t.title(), null, "/tasks/" + id, "task", id);
        }
    }

    @PostMapping(value = "/{id}/attachments", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    StoredFile attach(@PathVariable UUID id, @RequestPart("file") MultipartFile file) throws IOException {
        CurrentUser me = CurrentUsers.require();
        TaskRow t = load(id);
        if (!canView(t, me)) throw ApiException.notFound("Task");
        if (!canUpdate(t, me) && !me.can(Perm.PROJECT_CONTRIBUTE)) throw ApiException.forbidden();
        StoredFile f = files.store(new FileStore.Upload(file.getOriginalFilename(), file.getInputStream(), FileCategory.TASK_ATTACHMENT, "task", id));
        jdbc.sql("INSERT INTO task_attachment (task_id, file_id) VALUES (:t, :f)").param("t", id).param("f", f.id()).update();
        audit.activity("task", id, "ATTACHMENT_ADDED", Map.of("name", f.originalFilename()));
        return f;
    }

    @GetMapping("/{id}/attachments/{fileId}")
    ResponseEntity<InputStreamResource> download(@PathVariable UUID id, @PathVariable UUID fileId) {
        TaskRow t = load(id);
        if (!canView(t, CurrentUsers.require())) throw ApiException.notFound("Task");
        StoredFile f = files.find(fileId).filter(x -> "task".equals(x.ownerEntityType()) && id.equals(x.ownerEntityId())).orElseThrow(() -> ApiException.notFound("File"));
        return FileResponses.attachment(f, files.open(fileId));
    }

    @PostMapping("/{id}/dependencies")
    @Transactional
    TaskDetail addDependency(@PathVariable UUID id, @Valid @RequestBody DependencyWrite b) {
        CurrentUser me = CurrentUsers.require();
        TaskRow t = load(id);
        requireManage(t.projectId(), me);
        TaskRow dep = load(b.dependsOnTaskId());
        if (!dep.projectId().equals(t.projectId())) throw ApiException.field("dependsOnTaskId", "Dependencies must be in the same project.");
        if (id.equals(b.dependsOnTaskId()) || reaches(b.dependsOnTaskId(), id)) throw ApiException.field("dependsOnTaskId", "This would create a circular dependency.");
        jdbc.sql("INSERT INTO task_dependency (task_id, depends_on_task_id) VALUES (:t, :d) ON CONFLICT DO NOTHING").param("t", id).param("d", b.dependsOnTaskId()).update();
        return detail(id);
    }

    @DeleteMapping("/{id}/dependencies/{dependsOnTaskId}")
    @Transactional
    TaskDetail removeDependency(@PathVariable UUID id, @PathVariable UUID dependsOnTaskId) {
        requireManage(load(id).projectId(), CurrentUsers.require());
        jdbc.sql("DELETE FROM task_dependency WHERE task_id = :t AND depends_on_task_id = :d").param("t", id).param("d", dependsOnTaskId).update();
        return detail(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void delete(@PathVariable UUID id) {
        TaskRow t = load(id);
        requireManage(t.projectId(), CurrentUsers.require());
        if (!t.status().equals("TODO")) throw ApiException.invalid("TASK_STARTED", "Only tasks that have not started can be deleted.");
        jdbc.sql("DELETE FROM task WHERE id = :id").param("id", id).update();
        audit.activity("project", t.projectId(), "TASK_DELETED", Map.of("title", t.title()));
    }

    /** Depth-first search: does {@code from} (transitively) depend on {@code target}? */
    private boolean reaches(UUID from, UUID target) {
        Deque<UUID> stack = new ArrayDeque<>(List.of(from));
        Set<UUID> seen = new HashSet<>();
        while (!stack.isEmpty()) {
            UUID cur = stack.pop();
            if (cur.equals(target)) return true;
            if (!seen.add(cur)) continue;
            stack.addAll(jdbc.sql("SELECT depends_on_task_id FROM task_dependency WHERE task_id = :t").param("t", cur).query(UUID.class).list());
        }
        return false;
    }

    private TaskRow load(UUID id) {
        LocalDate today = clock.today();
        return jdbc.sql(SELECT + " WHERE t.id = :id").param("id", id).query((rs, n) -> row(rs, today)).optional().orElseThrow(() -> ApiException.notFound("Task"));
    }

    private boolean canView(TaskRow t, CurrentUser me) {
        return me.can(Perm.TASK_MANAGE_ALL) || me.id().equals(t.assigneeId()) || projects.canView(t.projectId(), me);
    }

    private boolean canUpdate(TaskRow t, CurrentUser me) {
        return me.can(Perm.TASK_MANAGE_ALL) || projects.canManage(t.projectId(), me) || (me.can(Perm.TASK_UPDATE_OWN) && me.id().equals(t.assigneeId()));
    }

    private void requireManage(UUID projectId, CurrentUser me) {
        if (me.can(Perm.TASK_MANAGE_ALL)) { projects.find(projectId).orElseThrow(() -> ApiException.notFound("Project")); return; }
        if (!projects.canView(projectId, me)) throw ApiException.notFound("Project");
        if (!projects.canManage(projectId, me)) throw ApiException.forbidden();
    }

    /** Assignees must be active employees; they are added to the project team if needed. */
    private UserSummary requireAssignable(UUID projectId, UUID userId) {
        UserSummary u = users.requireActiveEmployee(userId);
        jdbc.sql("INSERT INTO project_member (project_id, user_id, project_role, added_by) VALUES (:p, :u, 'MEMBER', :by) ON CONFLICT DO NOTHING")
                .param("p", projectId).param("u", userId).param("by", CurrentUsers.require().id()).update();
        return u;
    }

    private void history(UUID taskId, String from, String to, UUID by) {
        jdbc.sql("INSERT INTO task_status_history (id, task_id, from_status, to_status, changed_by) VALUES (:id, :t, :f, :to, :by)")
                .param("id", Ids.newId()).param("t", taskId).param("f", from).param("to", to).param("by", by).update();
    }

    private void notifyAssignee(UUID taskId, UserSummary assignee, String title, UUID projectId, LocalDate due) {
        String project = projects.find(projectId).map(ProjectsApi.ProjectRef::name).orElse("");
        notifications.notify(assignee.id(), "TASK_ASSIGNED", "New task: " + title, project, "/tasks/" + taskId, "task", taskId);
        email.enqueue(new EmailMessage("task-assigned", assignee.email(), Map.of("name", assignee.fullName(), "taskTitle", title, "projectName", project,
                "dueDate", due == null ? "no due date" : com.mkh.agencyos.documents.MoneyText.date(due), "link", "/tasks/" + taskId),
                "task-assigned:" + taskId + ":" + assignee.id(), false, "task", taskId));
    }

    static TaskRow row(java.sql.ResultSet rs, LocalDate today) throws java.sql.SQLException {
        LocalDate due = Db.date(rs, "due_date");
        String status = rs.getString("status");
        return new TaskRow(Db.uuid(rs, "id"), Db.uuid(rs, "project_id"), rs.getString("project_name"), Db.uuid(rs, "milestone_id"), rs.getString("milestone_title"),
                rs.getString("title"), Db.uuid(rs, "assignee_id"), rs.getString("assignee_name"), rs.getString("priority"), status, due,
                due != null && due.isBefore(today) && !status.equals("DONE"), rs.getString("blocked_reason"), Db.instant(rs, "completed_at"),
                rs.getString("creator_name"), Db.instant(rs, "created_at"), rs.getLong("comment_count"), rs.getLong("open_deps"), rs.getInt("version"),
                rs.getBoolean("client_visible"));
    }
}
