package com.mkh.agencyos.projects.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.files.FileResponses;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.files.StoredFile;
import com.mkh.agencyos.growthpartners.PortalScope;
import com.mkh.agencyos.notifications.InAppNotifications;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Client portal: the Growth Partner's own projects (C-33). Every query is filtered by the caller's client id from
 * {@link PortalScope}; a project of another client answers 404, exactly like a project that does not exist.
 * What the client sees is deliberately narrower than the internal view (assumptions A-26..A-28, docs/00 §6):
 * milestones, tasks marked "show to client", approved deliverables, files shared with the client and CLIENT messages.
 * Internal notes, budgets, team workload, internal comments and unshared files are never returned.
 */
@RestController
@RequestMapping("/api/v1/portal/projects")
@PreAuthorize(Perm.HAS + Perm.PORTAL_PROJECT_VIEW + Perm.END)
class PortalProjectController {

    record ProjectCard(UUID id, String projectCode, String name, String serviceName, String status, int progressPercent, LocalDate startDate,
                       LocalDate expectedDeliveryDate, LocalDate actualCompletionDate, String projectManager, Instant updatedAt) { }
    record Milestone(UUID id, String title, String description, LocalDate dueDate, String status, Instant completedAt) { }
    record Task(UUID id, String title, String milestoneTitle, String status, LocalDate dueDate, Instant completedAt) { }
    record Deliverable(UUID id, String title, int versionNo, UUID fileId, String fileName, long sizeBytes, Instant approvedAt) { }
    record Document(UUID id, String fileName, String contentType, long sizeBytes, Instant sharedAt) { }
    record Message(UUID id, String author, boolean fromClient, String body, Instant createdAt) { }
    record StatusChange(String toStatus, Instant changedAt) { }
    record ProjectView(ProjectCard project, String description, List<Milestone> milestones, List<Task> tasks, List<Deliverable> deliverables,
                       List<Document> documents, List<Message> messages, List<StatusChange> history) { }
    record MessageWrite(@NotBlank @Size(max = 5000) String body) { }

    static final String CARD = """
            SELECT p.id, p.project_code, p.name, s.name AS service_name, p.status, p.progress_percent, p.start_date, p.expected_delivery_date,
                   p.actual_completion_date, pm.full_name AS pm_name, p.updated_at, p.description
            FROM project p LEFT JOIN service s ON s.id = p.service_id LEFT JOIN app_user pm ON pm.id = p.project_manager_id
            """;

    private final JdbcClient jdbc;
    private final PortalScope scope;
    private final FileStore files;
    private final InAppNotifications notifications;
    private final AuditTrail audit;

    PortalProjectController(JdbcClient jdbc, PortalScope scope, FileStore files, InAppNotifications notifications, AuditTrail audit) {
        this.jdbc = jdbc; this.scope = scope; this.files = files; this.notifications = notifications; this.audit = audit;
    }

    @GetMapping
    List<ProjectCard> list() {
        UUID client = scope.requireClientId();
        return jdbc.sql(CARD + "WHERE p.client_id = :c ORDER BY CASE WHEN p.status IN ('COMPLETED','CANCELLED') THEN 1 ELSE 0 END, p.updated_at DESC")
                .param("c", client).query((rs, n) -> card(rs)).list();
    }

    @GetMapping("/{id}")
    ProjectView detail(@PathVariable UUID id) {
        UUID client = scope.requireClientId();
        var p = jdbc.sql(CARD + "WHERE p.id = :id AND p.client_id = :c").param("id", id).param("c", client)
                .query((rs, n) -> Map.entry(card(rs), String.valueOf(rs.getString("description")))).optional()
                .orElseThrow(() -> ApiException.notFound("Project"));
        List<Milestone> milestones = jdbc.sql("""
                SELECT id, title, description, due_date, status, completed_at FROM milestone WHERE project_id = :p AND status <> 'CANCELLED'
                ORDER BY sort_order, due_date NULLS LAST""").param("p", id)
                .query((rs, n) -> new Milestone(Db.uuid(rs, "id"), rs.getString("title"), rs.getString("description"), Db.date(rs, "due_date"),
                        rs.getString("status"), Db.instant(rs, "completed_at"))).list();
        List<Task> tasks = jdbc.sql("""
                SELECT t.id, t.title, m.title AS milestone_title, t.status, t.due_date, t.completed_at FROM task t LEFT JOIN milestone m ON m.id = t.milestone_id
                WHERE t.project_id = :p AND t.client_visible ORDER BY t.sort_order, t.due_date NULLS LAST, t.created_at""").param("p", id)
                .query((rs, n) -> new Task(Db.uuid(rs, "id"), rs.getString("title"), rs.getString("milestone_title"), rs.getString("status"),
                        Db.date(rs, "due_date"), Db.instant(rs, "completed_at"))).list();
        List<Deliverable> deliverables = jdbc.sql("""
                SELECT d.id, d.title, d.version_no, d.file_id, f.original_filename, f.size_bytes, d.reviewed_at FROM project_deliverable d
                JOIN uploaded_file f ON f.id = d.file_id WHERE d.project_id = :p AND d.status = 'APPROVED' ORDER BY d.reviewed_at DESC""").param("p", id)
                .query((rs, n) -> new Deliverable(Db.uuid(rs, "id"), rs.getString("title"), rs.getInt("version_no"), Db.uuid(rs, "file_id"),
                        rs.getString("original_filename"), rs.getLong("size_bytes"), Db.instant(rs, "reviewed_at"))).list();
        List<Document> documents = files.forOwner("project", id).stream().filter(StoredFile::clientVisible)
                .map(f -> new Document(f.id(), f.originalFilename(), f.contentType(), f.sizeBytes(), f.createdAt())).toList();
        List<Message> messages = jdbc.sql("""
                SELECT c.id, u.full_name, (u.role = 'GROWTH_PARTNER') AS from_client, c.body, c.created_at FROM project_comment c
                JOIN app_user u ON u.id = c.author_id WHERE c.project_id = :p AND c.visibility = 'CLIENT' ORDER BY c.created_at""").param("p", id)
                .query((rs, n) -> new Message(rs.getObject(1, UUID.class), rs.getString(2), rs.getBoolean(3), rs.getString(4), rs.getTimestamp(5).toInstant()))
                .list();
        List<StatusChange> history = jdbc.sql("SELECT to_status, changed_at FROM project_status_history WHERE project_id = :p ORDER BY changed_at")
                .param("p", id).query((rs, n) -> new StatusChange(rs.getString(1), rs.getTimestamp(2).toInstant())).list();
        String desc = "null".equals(p.getValue()) ? null : p.getValue();
        return new ProjectView(p.getKey(), desc, milestones, tasks, deliverables, documents, messages, history);
    }

    /** A message from the client to the project team (always CLIENT visibility). Notifies the project manager and team. */
    @PostMapping("/{id}/messages")
    @PreAuthorize(Perm.HAS + Perm.PORTAL_MESSAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    ProjectView message(@PathVariable UUID id, @Valid @RequestBody MessageWrite b) {
        UUID client = scope.requireClientId();
        CurrentUser me = CurrentUsers.require();
        String name = jdbc.sql("SELECT name FROM project WHERE id = :id AND client_id = :c").param("id", id).param("c", client).query(String.class)
                .optional().orElseThrow(() -> ApiException.notFound("Project"));
        jdbc.sql("INSERT INTO project_comment (id, project_id, author_id, body, visibility) VALUES (:id, :p, :a, :b, 'CLIENT')")
                .param("id", Ids.newId()).param("p", id).param("a", me.id()).param("b", b.body().trim()).update();
        String author = jdbc.sql("SELECT full_name FROM app_user WHERE id = :id").param("id", me.id()).query(String.class).single();
        Set<UUID> team = new LinkedHashSet<>(jdbc.sql("""
                SELECT u.id FROM project_member m JOIN app_user u ON u.id = m.user_id WHERE m.project_id = :p AND u.status = 'ACTIVE'
                UNION SELECT project_manager_id FROM project WHERE id = :p AND project_manager_id IS NOT NULL""").param("p", id).query(UUID.class).list());
        team.forEach(u -> notifications.notify(u, "CLIENT_MESSAGE", "Client message on " + name, author, "/projects/" + id, "project", id));
        audit.activity("project", id, "CLIENT_MESSAGE_RECEIVED", Map.of("from", author));
        return detail(id);
    }

    /** Downloads an approved deliverable or a file shared with the client. Anything else answers 404. */
    @GetMapping("/{id}/files/{fileId}")
    ResponseEntity<InputStreamResource> download(@PathVariable UUID id, @PathVariable UUID fileId) {
        UUID client = scope.requireClientId();
        boolean ownProject = jdbc.sql("SELECT count(*) > 0 FROM project WHERE id = :id AND client_id = :c").param("id", id).param("c", client)
                .query(Boolean.class).single();
        if (!ownProject) throw ApiException.notFound("Project");
        boolean approvedDeliverable = jdbc.sql("SELECT count(*) > 0 FROM project_deliverable WHERE project_id = :p AND file_id = :f AND status = 'APPROVED'")
                .param("p", id).param("f", fileId).query(Boolean.class).single();
        StoredFile f = files.find(fileId).filter(x -> "project".equals(x.ownerEntityType()) && id.equals(x.ownerEntityId()))
                .filter(x -> approvedDeliverable || x.clientVisible()).orElseThrow(() -> ApiException.notFound("File"));
        return FileResponses.attachment(f, files.open(fileId));
    }

    private static ProjectCard card(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ProjectCard(Db.uuid(rs, "id"), rs.getString("project_code"), rs.getString("name"), rs.getString("service_name"), rs.getString("status"),
                rs.getInt("progress_percent"), Db.date(rs, "start_date"), Db.date(rs, "expected_delivery_date"), Db.date(rs, "actual_completion_date"),
                rs.getString("pm_name"), Db.instant(rs, "updated_at"));
    }
}
