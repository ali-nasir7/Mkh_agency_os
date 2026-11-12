package com.mkh.agencyos.projects.internal;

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
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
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

/** Projects (MP §6.F). Members see their projects; managers (project role or PROJECT_MANAGE_ALL) change them. */
@RestController
@RequestMapping("/api/v1/projects")
class ProjectController {

    record ProjectRow(UUID id, String projectCode, String name, UUID clientId, String clientName, UUID serviceId, String serviceName,
                      UUID projectManagerId, String projectManager, LocalDate startDate, LocalDate expectedDeliveryDate, LocalDate actualCompletionDate,
                      BigDecimal budget, String budgetCurrency, String status, String priority, int progressPercent, long openTasks, long overdueTasks,
                      boolean delayed, Instant createdAt, int version) { }
    record Member(UUID userId, String name, String designation, String projectRole) { }
    record Milestone(UUID id, String title, String description, LocalDate dueDate, String status, Instant completedAt, int sortOrder) { }
    record Comment(UUID id, String author, String body, Instant createdAt, String visibility, boolean fromClient) { }
    record Deliverable(UUID id, String title, UUID milestoneId, UUID fileId, String fileName, long sizeBytes, int versionNo, String status,
                       String submittedBy, Instant submittedAt, String reviewedBy, Instant reviewedAt, String reviewNote) { }
    record History(String fromStatus, String toStatus, String changedBy, Instant changedAt, String note) { }
    record ProjectDetail(ProjectRow project, String description, String internalNotes, boolean canManage, List<Member> members,
                         List<Milestone> milestones, List<Comment> comments, List<Deliverable> deliverables, List<StoredFile> files,
                         List<History> history, Map<String, Long> taskCounts) { }
    record ProjectWrite(@NotNull UUID clientId, UUID serviceId, @NotBlank @Size(max = 160) String name, @Size(max = 10000) String description,
                        UUID projectManagerId, LocalDate startDate, LocalDate expectedDeliveryDate, @DecimalMin("0") BigDecimal budget,
                        @Pattern(regexp = "PKR|USD|CAD|AED") String budgetCurrency, @Pattern(regexp = "LOW|MEDIUM|HIGH|URGENT") String priority,
                        @Size(max = 10000) String internalNotes, Integer version) { }
    record StatusChange(@NotNull @Pattern(regexp = "PLANNING|ACTIVE|ON_HOLD|IN_REVIEW|COMPLETED|CANCELLED") String status, LocalDate actualCompletionDate,
                        @Size(max = 300) String note, int version) { }
    record Progress(@Min(0) @Max(100) int progressPercent) { }
    record MemberWrite(@NotNull UUID userId, @Pattern(regexp = "MANAGER|MEMBER") String projectRole) { }
    record MilestoneWrite(UUID id, @NotBlank @Size(max = 160) String title, @Size(max = 4000) String description, LocalDate dueDate,
                          @Pattern(regexp = "OPEN|DONE|CANCELLED") String status, int sortOrder) { }
    record CommentWrite(@NotBlank @Size(max = 10000) String body, @Pattern(regexp = "INTERNAL|CLIENT") String visibility) { }
    record SharingRequest(boolean shared) { }
    record Review(@NotNull @Pattern(regexp = "APPROVED|CHANGES_REQUESTED") String decision, @Size(max = 1000) String note) { }

    static final Map<String, String> SORTS = Map.of("name", "p.name", "createdAt", "p.created_at", "expectedDeliveryDate", "p.expected_delivery_date",
            "status", "p.status", "progress", "p.progress_percent");

    static final String SELECT = """
            SELECT p.*, c.name AS client_name, COALESCE(c.company, c.name) AS client_display, s.name AS service_name, pm.full_name AS pm_name,
              (SELECT count(*) FROM task t WHERE t.project_id = p.id AND t.status <> 'DONE') AS open_tasks,
              (SELECT count(*) FROM task t WHERE t.project_id = p.id AND t.status <> 'DONE' AND t.due_date < :today) AS overdue_tasks
            FROM project p JOIN client c ON c.id = p.client_id LEFT JOIN service s ON s.id = p.service_id LEFT JOIN app_user pm ON pm.id = p.project_manager_id
            """;

    private final JdbcClient jdbc;
    private final ProjectsApi projects;
    private final FileStore files;
    private final AuditTrail audit;
    private final UserDirectory users;
    private final EmailOutbox email;
    private final InAppNotifications notifications;
    private final BusinessClock clock;

    ProjectController(JdbcClient jdbc, ProjectsApi projects, FileStore files, AuditTrail audit, UserDirectory users, EmailOutbox email,
                      InAppNotifications notifications, BusinessClock clock) {
        this.jdbc = jdbc; this.projects = projects; this.files = files; this.audit = audit; this.users = users; this.email = email;
        this.notifications = notifications; this.clock = clock;
    }

    @GetMapping
    PageResponse<ProjectRow> list(@RequestParam(required = false) String q, @RequestParam(required = false) List<String> status,
                                  @RequestParam(required = false) UUID clientId, @RequestParam(required = false) UUID projectManagerId,
                                  @RequestParam(required = false) Boolean delayed, @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "25") int size, @RequestParam(defaultValue = "createdAt,desc") String sort) {
        CurrentUser me = CurrentUsers.require();
        boolean all = me.can(Perm.PROJECT_MANAGE_ALL);
        if (!all && !me.can(Perm.WORK_VIEW_OWN)) throw ApiException.forbidden();
        int s = Math.clamp(size, 1, 100);
        String[] sp = sort.split(",");
        String order = SORTS.get(sp[0]);
        if (order == null) throw ApiException.field("sort", "Sorting by '" + sp[0] + "' is not supported.");
        order += (sp.length > 1 && sp[1].equalsIgnoreCase("desc") ? " DESC NULLS LAST" : " ASC NULLS LAST") + ", p.id";
        StringBuilder w = new StringBuilder(" WHERE (CAST(:q AS text) IS NULL OR p.name ILIKE :q OR p.project_code ILIKE :q OR c.name ILIKE :q OR c.company ILIKE :q)");
        if (status != null && !status.isEmpty()) w.append(" AND p.status IN (:status)");
        w.append(" AND (CAST(:client AS uuid) IS NULL OR p.client_id = :client) AND (CAST(:pm AS uuid) IS NULL OR p.project_manager_id = :pm)");
        if (Boolean.TRUE.equals(delayed)) w.append(" AND p.status IN ('PLANNING','ACTIVE','ON_HOLD','IN_REVIEW') AND p.expected_delivery_date < :today");
        if (!all) w.append(" AND p.id IN (SELECT project_id FROM project_member WHERE user_id = :me)");
        var count = jdbc.sql("SELECT count(*) FROM project p JOIN client c ON c.id = p.client_id" + w);
        var query = jdbc.sql(SELECT + w + " ORDER BY " + order + " LIMIT :lim OFFSET :off");
        LocalDate today = clock.today();
        count = count.param("q", Db.like(q)).param("client", clientId).param("pm", projectManagerId).param("me", me.id()).param("today", today);
        query = query.param("q", Db.like(q)).param("client", clientId).param("pm", projectManagerId).param("me", me.id()).param("today", today)
                .param("lim", s).param("off", (long) page * s);
        if (status != null && !status.isEmpty()) { count = count.param("status", status); query = query.param("status", status); }
        long total = count.query(Long.class).single();
        List<ProjectRow> rows = query.query((rs, n) -> row(rs, today)).list();
        return new PageResponse<>(rows, page, s, total, (int) Math.ceil(total / (double) s));
    }

    @GetMapping("/options")
    List<ProjectRow> options() {
        CurrentUser me = CurrentUsers.require();
        boolean all = me.can(Perm.PROJECT_MANAGE_ALL);
        if (!all && !me.can(Perm.WORK_VIEW_OWN)) throw ApiException.forbidden();
        LocalDate today = clock.today();
        return jdbc.sql(SELECT + " WHERE p.status NOT IN ('COMPLETED','CANCELLED')" + (all ? "" : " AND p.id IN (SELECT project_id FROM project_member WHERE user_id = :me)")
                + " ORDER BY p.name").param("me", me.id()).param("today", today).query((rs, n) -> row(rs, today)).list();
    }

    @GetMapping("/{id}")
    ProjectDetail detail(@PathVariable UUID id) {
        CurrentUser me = CurrentUsers.require();
        if (!projects.canView(id, me)) throw ApiException.notFound("Project");
        LocalDate today = clock.today();
        var p = jdbc.sql(SELECT + " WHERE p.id = :id").param("id", id).param("today", today)
                .query((rs, n) -> Map.entry(row(rs, today), new String[] {rs.getString("description"), rs.getString("internal_notes")})).single();
        List<Member> members = jdbc.sql("""
                SELECT m.user_id, u.full_name, e.designation, m.project_role FROM project_member m JOIN app_user u ON u.id = m.user_id
                LEFT JOIN employee_profile e ON e.user_id = m.user_id WHERE m.project_id = :id ORDER BY m.project_role, u.full_name""").param("id", id)
                .query((rs, n) -> new Member(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4))).list();
        List<Milestone> milestones = jdbc.sql("SELECT * FROM milestone WHERE project_id = :id ORDER BY sort_order, due_date NULLS LAST").param("id", id)
                .query((rs, n) -> new Milestone(Db.uuid(rs, "id"), rs.getString("title"), rs.getString("description"), Db.date(rs, "due_date"),
                        rs.getString("status"), Db.instant(rs, "completed_at"), rs.getInt("sort_order"))).list();
        List<Comment> comments = jdbc.sql("""
                SELECT c.id, u.full_name, c.body, c.created_at, c.visibility, (u.role = 'GROWTH_PARTNER') AS from_client
                FROM project_comment c JOIN app_user u ON u.id = c.author_id WHERE c.project_id = :id ORDER BY c.created_at DESC LIMIT 200""")
                .param("id", id).query((rs, n) -> new Comment(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant(),
                        rs.getString(5), rs.getBoolean(6))).list();
        List<Deliverable> deliverables = jdbc.sql("""
                SELECT d.*, f.original_filename, f.size_bytes, su.full_name AS submitter, ru.full_name AS reviewer FROM project_deliverable d
                JOIN uploaded_file f ON f.id = d.file_id JOIN app_user su ON su.id = d.submitted_by LEFT JOIN app_user ru ON ru.id = d.reviewed_by
                WHERE d.project_id = :id ORDER BY d.submitted_at DESC""").param("id", id)
                .query((rs, n) -> new Deliverable(Db.uuid(rs, "id"), rs.getString("title"), Db.uuid(rs, "milestone_id"), Db.uuid(rs, "file_id"),
                        rs.getString("original_filename"), rs.getLong("size_bytes"), rs.getInt("version_no"), rs.getString("status"), rs.getString("submitter"),
                        Db.instant(rs, "submitted_at"), rs.getString("reviewer"), Db.instant(rs, "reviewed_at"), rs.getString("review_note"))).list();
        List<History> history = jdbc.sql("""
                SELECT h.from_status, h.to_status, u.full_name, h.changed_at, h.note FROM project_status_history h LEFT JOIN app_user u ON u.id = h.changed_by
                WHERE h.project_id = :id ORDER BY h.changed_at DESC""").param("id", id)
                .query((rs, n) -> new History(rs.getString(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant(), rs.getString(5))).list();
        Map<String, Long> counts = new java.util.LinkedHashMap<>();
        jdbc.sql("SELECT status, count(*) FROM task WHERE project_id = :id GROUP BY status").param("id", id)
                .query((rs, n) -> counts.put(rs.getString(1), rs.getLong(2))).list();
        return new ProjectDetail(p.getKey(), p.getValue()[0], p.getValue()[1], projects.canManage(id, me), members, milestones, comments, deliverables,
                files.forOwner("project", id), history, counts);
    }

    @PostMapping
    @PreAuthorize(Perm.HAS + Perm.PROJECT_MANAGE_ALL + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    ProjectDetail create(@Valid @RequestBody ProjectWrite b) {
        if (b.projectManagerId() != null) users.requireActiveEmployee(b.projectManagerId());
        dates(b.startDate(), b.expectedDeliveryDate());
        UUID id = projects.create(new ProjectsApi.NewProject(b.clientId(), b.serviceId(), b.name(), b.description(), b.projectManagerId(), b.startDate(),
                b.expectedDeliveryDate(), b.budget(), b.budgetCurrency() == null ? "PKR" : b.budgetCurrency(), null));
        jdbc.sql("UPDATE project SET priority = COALESCE(:p, priority), internal_notes = :n WHERE id = :id").param("p", b.priority()).param("n", b.internalNotes()).param("id", id).update();
        return detail(id);
    }

    @PutMapping("/{id}")
    @Transactional
    ProjectDetail update(@PathVariable UUID id, @Valid @RequestBody ProjectWrite b) {
        requireManage(id);
        dates(b.startDate(), b.expectedDeliveryDate());
        UUID oldPm = projects.find(id).map(ProjectsApi.ProjectRef::projectManagerId).orElse(null);
        if (b.projectManagerId() != null && !b.projectManagerId().equals(oldPm)) users.requireActiveEmployee(b.projectManagerId());
        Db.requireUpdated(jdbc.sql("""
                UPDATE project SET client_id = :client, service_id = :svc, name = :name, description = :desc, project_manager_id = :pm, start_date = :start,
                  expected_delivery_date = :due, budget = :budget, budget_currency = :cur, priority = COALESCE(:prio, priority), internal_notes = :notes,
                  version = version + 1 WHERE id = :id AND version = :v""")
                .param("client", b.clientId()).param("svc", b.serviceId()).param("name", b.name().trim()).param("desc", b.description())
                .param("pm", b.projectManagerId()).param("start", b.startDate()).param("due", b.expectedDeliveryDate()).param("budget", b.budget())
                .param("cur", b.budget() == null ? null : (b.budgetCurrency() == null ? "PKR" : b.budgetCurrency())).param("prio", b.priority())
                .param("notes", b.internalNotes()).param("id", id).param("v", b.version() == null ? -1 : b.version()).update());
        if (b.projectManagerId() != null && !b.projectManagerId().equals(oldPm)) {
            jdbc.sql("""
                    INSERT INTO project_member (project_id, user_id, project_role, added_by) VALUES (:p, :u, 'MANAGER', :by)
                    ON CONFLICT (project_id, user_id) DO UPDATE SET project_role = 'MANAGER'""")
                    .param("p", id).param("u", b.projectManagerId()).param("by", CurrentUsers.require().id()).update();
        }
        audit.activity("project", id, "UPDATED", Map.of());
        return detail(id);
    }

    @PostMapping("/{id}/status")
    @Transactional
    ProjectDetail status(@PathVariable UUID id, @Valid @RequestBody StatusChange b) {
        requireManage(id);
        String from = jdbc.sql("SELECT status FROM project WHERE id = :id FOR UPDATE").param("id", id).query(String.class).single();
        if (from.equals(b.status())) return detail(id);
        LocalDate completion = b.status().equals("COMPLETED") ? (b.actualCompletionDate() == null ? clock.today() : b.actualCompletionDate()) : null;
        Db.requireUpdated(jdbc.sql("""
                UPDATE project SET status = :s, actual_completion_date = :done, progress_percent = CASE WHEN :s = 'COMPLETED' THEN 100 ELSE progress_percent END,
                  version = version + 1 WHERE id = :id AND version = :v""")
                .param("s", b.status()).param("done", completion).param("id", id).param("v", b.version()).update());
        jdbc.sql("INSERT INTO project_status_history (id, project_id, from_status, to_status, changed_by, note) VALUES (:hid, :p, :f, :t, :by, :note)")
                .param("hid", Ids.newId()).param("p", id).param("f", from).param("t", b.status()).param("by", CurrentUsers.require().id()).param("note", b.note()).update();
        audit.activity("project", id, "STATUS_CHANGED", Map.of("from", from, "to", b.status()));
        notifyMembers(id, b.status());
        return detail(id);
    }

    /** Members report progress (MP §5 "update project progress"). */
    @PostMapping("/{id}/progress")
    @Transactional
    ProjectDetail progress(@PathVariable UUID id, @Valid @RequestBody Progress b) {
        requireContribute(id);
        Db.requireFound(jdbc.sql("UPDATE project SET progress_percent = :p WHERE id = :id AND status NOT IN ('COMPLETED','CANCELLED')").param("p", b.progressPercent())
                .param("id", id).update(), "Open project");
        audit.activity("project", id, "PROGRESS_UPDATED", Map.of("percent", b.progressPercent()));
        return detail(id);
    }

    @PostMapping("/{id}/members")
    @Transactional
    ProjectDetail addMember(@PathVariable UUID id, @Valid @RequestBody MemberWrite b) {
        CurrentUser me = CurrentUsers.require();
        if (!me.can(Perm.EMPLOYEE_ASSIGNMENT_MANAGE) && !projects.canManage(id, me)) throw ApiException.forbidden();
        var user = users.requireActiveEmployee(b.userId());
        String role = b.projectRole() == null ? "MEMBER" : b.projectRole();
        jdbc.sql("""
                INSERT INTO project_member (project_id, user_id, project_role, added_by) VALUES (:p, :u, :r, :by)
                ON CONFLICT (project_id, user_id) DO UPDATE SET project_role = EXCLUDED.project_role""")
                .param("p", id).param("u", b.userId()).param("r", role).param("by", me.id()).update();
        audit.activity("project", id, "MEMBER_ADDED", Map.of("user", user.fullName(), "role", role));
        String name = projects.find(id).orElseThrow().name();
        notifications.notify(b.userId(), "PROJECT_ASSIGNED", "You were added to " + name, null, "/projects/" + id, "project", id);
        return detail(id);
    }

    @DeleteMapping("/{id}/members/{userId}")
    @Transactional
    ProjectDetail removeMember(@PathVariable UUID id, @PathVariable UUID userId) {
        CurrentUser me = CurrentUsers.require();
        if (!me.can(Perm.EMPLOYEE_ASSIGNMENT_MANAGE) && !projects.canManage(id, me)) throw ApiException.forbidden();
        long open = jdbc.sql("SELECT count(*) FROM task WHERE project_id = :p AND assignee_id = :u AND status <> 'DONE'").param("p", id).param("u", userId).query(Long.class).single();
        if (open > 0) throw ApiException.invalid("HAS_OPEN_TASKS", "This person still has " + open + " open tasks here. Reassign them first.");
        jdbc.sql("DELETE FROM project_member WHERE project_id = :p AND user_id = :u").param("p", id).param("u", userId).update();
        audit.activity("project", id, "MEMBER_REMOVED", Map.of("user", userId.toString()));
        return detail(id);
    }

    @PostMapping("/{id}/milestones")
    @Transactional
    ProjectDetail milestone(@PathVariable UUID id, @Valid @RequestBody MilestoneWrite b) {
        requireManage(id);
        String status = b.status() == null ? "OPEN" : b.status();
        if (b.id() == null) {
            jdbc.sql("INSERT INTO milestone (id, project_id, title, description, due_date, status, completed_at, sort_order) VALUES (:id, :p, :t, :d, :due, :s, CASE WHEN :s = 'DONE' THEN now() END, :o)")
                    .param("id", Ids.newId()).param("p", id).param("t", b.title().trim()).param("d", b.description()).param("due", b.dueDate()).param("s", status)
                    .param("o", b.sortOrder()).update();
        } else {
            Db.requireFound(jdbc.sql("""
                    UPDATE milestone SET title = :t, description = :d, due_date = :due, status = :s, sort_order = :o,
                      completed_at = CASE WHEN :s = 'DONE' THEN COALESCE(completed_at, now()) ELSE NULL END WHERE id = :mid AND project_id = :p""")
                    .param("t", b.title().trim()).param("d", b.description()).param("due", b.dueDate()).param("s", status).param("o", b.sortOrder())
                    .param("mid", b.id()).param("p", id).update(), "Milestone");
        }
        audit.activity("project", id, "MILESTONE_SAVED", Map.of("title", b.title()));
        return detail(id);
    }

    @PostMapping("/{id}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void comment(@PathVariable UUID id, @Valid @RequestBody CommentWrite b) {
        requireContribute(id);
        String visibility = b.visibility() == null ? "INTERNAL" : b.visibility();
        jdbc.sql("INSERT INTO project_comment (id, project_id, author_id, body, visibility) VALUES (:id, :p, :a, :b, :v)")
                .param("id", Ids.newId()).param("p", id).param("a", CurrentUsers.require().id()).param("b", b.body().trim()).param("v", visibility).update();
        if (visibility.equals("CLIENT")) {
            // A message to the client: tell every active portal account of the project's client (C-33).
            String name = projects.find(id).orElseThrow().name();
            jdbc.sql("""
                    SELECT g.user_id FROM growth_partner_profile g JOIN app_user u ON u.id = g.user_id JOIN project p ON p.client_id = g.client_id
                    WHERE p.id = :p AND u.status = 'ACTIVE'""").param("p", id).query(UUID.class).list()
                    .forEach(u -> notifications.notify(u, "PORTAL_MESSAGE", "New message on " + name, null, "/portal/projects/" + id, "project", id));
            audit.activity("project", id, "CLIENT_MESSAGE_SENT", Map.of());
        }
    }

    /** Shares a project file with the client's portal accounts, or withdraws it (A-28). */
    @PostMapping("/{id}/files/{fileId}/sharing")
    @Transactional
    ProjectDetail share(@PathVariable UUID id, @PathVariable UUID fileId, @RequestBody SharingRequest b) {
        requireManage(id);
        StoredFile f = files.find(fileId).filter(x -> "project".equals(x.ownerEntityType()) && id.equals(x.ownerEntityId()))
                .orElseThrow(() -> ApiException.notFound("File"));
        files.setClientVisible(fileId, b.shared());
        audit.activity("project", id, b.shared() ? "FILE_SHARED_WITH_CLIENT" : "FILE_UNSHARED", Map.of("name", f.originalFilename()));
        return detail(id);
    }

    @PostMapping(value = "/{id}/files", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    StoredFile uploadFile(@PathVariable UUID id, @RequestPart("file") MultipartFile file) throws IOException {
        requireContribute(id);
        StoredFile f = files.store(new FileStore.Upload(file.getOriginalFilename(), file.getInputStream(), FileCategory.PROJECT_FILE, "project", id));
        audit.activity("project", id, "FILE_UPLOADED", Map.of("name", f.originalFilename()));
        return f;
    }

    /** Deliverable upload = submit for review (MP §5). A new upload with the same title becomes the next version. */
    @PostMapping(value = "/{id}/deliverables", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    ProjectDetail deliver(@PathVariable UUID id, @RequestPart("file") MultipartFile file, @RequestParam @NotBlank @Size(max = 160) String title,
                          @RequestParam(required = false) UUID milestoneId) throws IOException {
        requireContribute(id);
        StoredFile f = files.store(new FileStore.Upload(file.getOriginalFilename(), file.getInputStream(), FileCategory.DELIVERABLE, "project", id));
        int version = jdbc.sql("SELECT COALESCE(max(version_no), 0) + 1 FROM project_deliverable WHERE project_id = :p AND lower(title) = lower(:t)")
                .param("p", id).param("t", title.trim()).query(Integer.class).single();
        jdbc.sql("INSERT INTO project_deliverable (id, project_id, milestone_id, file_id, title, version_no, submitted_by) VALUES (:id, :p, :m, :f, :t, :v, :by)")
                .param("id", Ids.newId()).param("p", id).param("m", milestoneId).param("f", f.id()).param("t", title.trim()).param("v", version)
                .param("by", CurrentUsers.require().id()).update();
        audit.activity("project", id, "DELIVERABLE_SUBMITTED", Map.of("title", title, "version", version));
        projects.find(id).map(ProjectsApi.ProjectRef::projectManagerId).filter(pm -> !pm.equals(CurrentUsers.require().id()))
                .ifPresent(pm -> notifications.notify(pm, "DELIVERABLE_SUBMITTED", "Deliverable to review: " + title, null, "/projects/" + id, "project", id));
        return detail(id);
    }

    @PostMapping("/{id}/deliverables/{deliverableId}/review")
    @Transactional
    ProjectDetail review(@PathVariable UUID id, @PathVariable UUID deliverableId, @Valid @RequestBody Review b) {
        requireManage(id);
        if (b.decision().equals("CHANGES_REQUESTED") && (b.note() == null || b.note().isBlank())) throw ApiException.field("note", "Say what needs to change.");
        Db.requireFound(jdbc.sql("UPDATE project_deliverable SET status = :s, reviewed_by = :by, reviewed_at = now(), review_note = :n WHERE id = :d AND project_id = :p AND status = 'SUBMITTED'")
                .param("s", b.decision()).param("by", CurrentUsers.require().id()).param("n", b.note()).param("d", deliverableId).param("p", id).update(), "Deliverable awaiting review");
        audit.activity("project", id, "DELIVERABLE_REVIEWED", Map.of("decision", b.decision()));
        return detail(id);
    }

    @GetMapping("/{id}/files/{fileId}")
    ResponseEntity<InputStreamResource> download(@PathVariable UUID id, @PathVariable UUID fileId) {
        if (!projects.canView(id, CurrentUsers.require())) throw ApiException.notFound("Project");
        StoredFile f = files.find(fileId).filter(x -> "project".equals(x.ownerEntityType()) && id.equals(x.ownerEntityId()))
                .orElseThrow(() -> ApiException.notFound("File"));
        return FileResponses.attachment(f, files.open(fileId));
    }

    private void notifyMembers(UUID projectId, String status) {
        String name = projects.find(projectId).orElseThrow().name();
        UUID me = CurrentUsers.require().id();
        jdbc.sql("SELECT u.id, u.email, u.full_name FROM project_member m JOIN app_user u ON u.id = m.user_id WHERE m.project_id = :p AND u.status = 'ACTIVE'")
                .param("p", projectId).query((rs, n) -> new Object[] {rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)}).list()
                .stream().filter(r -> !me.equals(r[0])).forEach(r -> {
                    notifications.notify((UUID) r[0], "PROJECT_STATUS", name + " is now " + status.replace('_', ' ').toLowerCase(), null, "/projects/" + projectId, "project", projectId);
                    email.enqueue(new EmailMessage("project-status", (String) r[1], Map.of("name", r[2], "projectName", name,
                            "status", status.replace('_', ' ').toLowerCase(), "link", "/projects/" + projectId),
                            "project-status:" + projectId + ":" + status + ":" + r[0] + ":" + Instant.now().toEpochMilli(), false, "project", projectId));
                });
    }

    private void requireManage(UUID id) {
        CurrentUser me = CurrentUsers.require();
        if (!projects.canView(id, me)) throw ApiException.notFound("Project");
        if (!projects.canManage(id, me)) throw ApiException.forbidden();
    }

    private void requireContribute(UUID id) {
        CurrentUser me = CurrentUsers.require();
        if (!projects.canView(id, me)) throw ApiException.notFound("Project");
        if (!me.can(Perm.PROJECT_MANAGE_ALL) && !me.can(Perm.PROJECT_CONTRIBUTE)) throw ApiException.forbidden();
    }

    private static void dates(LocalDate start, LocalDate due) {
        if (start != null && due != null && due.isBefore(start)) throw ApiException.field("expectedDeliveryDate", "Delivery date is before the start date.");
    }

    static ProjectRow row(java.sql.ResultSet rs, LocalDate today) throws java.sql.SQLException {
        LocalDate due = Db.date(rs, "expected_delivery_date");
        String status = rs.getString("status");
        boolean delayed = due != null && due.isBefore(today) && !status.equals("COMPLETED") && !status.equals("CANCELLED");
        return new ProjectRow(Db.uuid(rs, "id"), rs.getString("project_code"), rs.getString("name"), Db.uuid(rs, "client_id"), rs.getString("client_display"),
                Db.uuid(rs, "service_id"), rs.getString("service_name"), Db.uuid(rs, "project_manager_id"), rs.getString("pm_name"), Db.date(rs, "start_date"),
                due, Db.date(rs, "actual_completion_date"), rs.getBigDecimal("budget"), rs.getString("budget_currency"), status, rs.getString("priority"),
                rs.getInt("progress_percent"), rs.getLong("open_tasks"), rs.getLong("overdue_tasks"), delayed, Db.instant(rs, "created_at"), rs.getInt("version"));
    }
}
