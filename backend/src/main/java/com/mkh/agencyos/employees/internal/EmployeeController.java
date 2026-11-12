package com.mkh.agencyos.employees.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.web.PageResponse;
import com.mkh.agencyos.files.FileCategory;
import com.mkh.agencyos.files.FileResponses;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.files.StoredFile;
import com.mkh.agencyos.settings.SettingsApi;
import com.mkh.agencyos.users.AccessLevel;
import com.mkh.agencyos.users.AccountAdministration;
import com.mkh.agencyos.users.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.http.ResponseEntity;
import org.springframework.core.io.InputStreamResource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Employee management (MP §6.B). Account creation and profile changes need EMPLOYEE_ACCOUNT_MANAGE (Founder and Executive, C-34). */
@RestController
@RequestMapping("/api/v1/employees")
class EmployeeController {

    record EmployeeRow(UUID id, String fullName, String email, String phone, String employeeCode, String designation, UUID departmentId,
                       String department, String accountStatus, String accessLevel, String employmentStatus, String employmentType,
                       LocalDate joiningDate, long openTasks, long overdueTasks, long activeProjects, Instant lastLoginAt) { }
    record ProjectRef(UUID id, String name, String status, String projectRole) { }
    record ActivityRow(String action, String entityType, String entityId, Instant occurredAt) { }
    record EmployeeDetail(EmployeeRow employee, List<ProjectRef> projects, List<String> grants, List<ActivityRow> recentActivity,
                          long tasksDoneLast30Days, long tasksDoneOnTimeLast30Days, List<Attachment> attachments) { }
    record Attachment(UUID id, String fileName, String contentType, long sizeBytes, Instant uploadedAt) { }
    record InviteRequest(@NotBlank @Size(max = 120) String fullName, @NotBlank @Email @Size(max = 254) String email, @Size(max = 40) String phone,
                         @NotBlank @Size(max = 80) String designation, UUID departmentId, LocalDate joiningDate,
                         @Pattern(regexp = "FULL_TIME|PART_TIME|CONTRACT|INTERN") String employmentType, @NotNull AccessLevel accessLevel) { }
    record ProfileUpdate(@NotBlank @Size(max = 120) String fullName, @Size(max = 40) String phone, @NotBlank @Size(max = 80) String designation,
                         UUID departmentId, LocalDate joiningDate, @Pattern(regexp = "ACTIVE|ON_LEAVE|RESIGNED|TERMINATED") String employmentStatus,
                         @Pattern(regexp = "FULL_TIME|PART_TIME|CONTRACT|INTERN") String employmentType, @Size(max = 2000) String notes) { }
    record AccessLevelRequest(@NotNull AccessLevel accessLevel) { }
    record GrantsRequest(@NotNull Set<String> permissions) { }
    record SuspendRequest(@Size(max = 300) String reason) { }
    record Option(UUID id, String name, String designation) { }
    record Grantable(String code, String description) { }

    private static final String SELECT = """
            SELECT u.id, u.full_name, u.email, u.phone, e.employee_code, e.designation, e.department_id, d.name AS department, u.status,
                   u.access_level, e.employment_status, e.employment_type, e.joining_date, u.last_login_at,
                   (SELECT count(*) FROM task t WHERE t.assignee_id = u.id AND t.status <> 'DONE') AS open_tasks,
                   (SELECT count(*) FROM task t WHERE t.assignee_id = u.id AND t.status <> 'DONE' AND t.due_date < (now() AT TIME ZONE 'Asia/Karachi')::date) AS overdue_tasks,
                   (SELECT count(*) FROM project_member m JOIN project p ON p.id = m.project_id WHERE m.user_id = u.id AND p.status IN ('PLANNING','ACTIVE','IN_REVIEW','ON_HOLD')) AS active_projects
            FROM app_user u LEFT JOIN employee_profile e ON e.user_id = u.id LEFT JOIN department d ON d.id = e.department_id
            """;

    private final JdbcClient jdbc;
    private final AccountAdministration accounts;
    private final SettingsApi settings;
    private final AuditTrail audit;
    private final FileStore files;

    EmployeeController(JdbcClient jdbc, AccountAdministration accounts, SettingsApi settings, AuditTrail audit, FileStore files) {
        this.jdbc = jdbc; this.accounts = accounts; this.settings = settings; this.audit = audit; this.files = files;
    }

    @GetMapping
    @PreAuthorize(Perm.HAS + Perm.EMPLOYEE_VIEW_ALL + Perm.END)
    PageResponse<EmployeeRow> list(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
                                   @RequestParam(required = false) UUID departmentId, @RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "25") int size) {
        int s = Math.clamp(size, 1, 100);
        String where = " WHERE u.role = 'EMPLOYEE' AND (CAST(:q AS text) IS NULL OR u.full_name ILIKE :q OR u.email ILIKE :q OR e.designation ILIKE :q)"
                + " AND (CAST(:status AS text) IS NULL OR u.status = :status) AND (CAST(:dept AS uuid) IS NULL OR e.department_id = :dept)";
        long total = jdbc.sql("SELECT count(*) FROM app_user u LEFT JOIN employee_profile e ON e.user_id = u.id" + where)
                .param("q", Db.like(q)).param("status", status).param("dept", departmentId).query(Long.class).single();
        List<EmployeeRow> rows = jdbc.sql(SELECT + where + " ORDER BY u.full_name LIMIT :lim OFFSET :off")
                .param("q", Db.like(q)).param("status", status).param("dept", departmentId).param("lim", s).param("off", (long) page * s)
                .query(EmployeeController::row).list();
        return new PageResponse<>(rows, page, s, total, (int) Math.ceil(total / (double) s));
    }

    /** Active employees for assignment pickers. */
    @GetMapping("/options")
    @PreAuthorize(Perm.HAS + Perm.WORK_VIEW_OWN + Perm.END)
    List<Option> options() {
        return jdbc.sql("""
                SELECT u.id, u.full_name, e.designation FROM app_user u LEFT JOIN employee_profile e ON e.user_id = u.id
                WHERE u.role IN ('EMPLOYEE','FOUNDER') AND u.status = 'ACTIVE' ORDER BY u.full_name""")
                .query((rs, n) -> new Option(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3))).list();
    }

    @GetMapping("/grantable-permissions")
    @PreAuthorize(Perm.HAS + Perm.ACCESS_MANAGE + Perm.END)
    List<Grantable> grantable() {
        return jdbc.sql("SELECT code, description FROM permission WHERE permission_group = 'E' AND NOT founder_only ORDER BY code")
                .query((rs, n) -> new Grantable(rs.getString(1), rs.getString(2))).list();
    }

    @GetMapping("/{id}")
    EmployeeDetail detail(@PathVariable UUID id) {
        CurrentUser me = CurrentUsers.require();
        if (!me.can(Perm.EMPLOYEE_VIEW_ALL) && !me.id().equals(id)) throw ApiException.notFound("Employee");
        EmployeeRow row = jdbc.sql(SELECT + " WHERE u.id = :id AND u.role = 'EMPLOYEE'").param("id", id).query(EmployeeController::row)
                .optional().orElseThrow(() -> ApiException.notFound("Employee"));
        List<ProjectRef> projects = jdbc.sql("""
                SELECT p.id, p.name, p.status, m.project_role FROM project_member m JOIN project p ON p.id = m.project_id
                WHERE m.user_id = :id ORDER BY p.status, p.name""").param("id", id)
                .query((rs, n) -> new ProjectRef(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4))).list();
        List<String> grants = jdbc.sql("SELECT permission_code FROM user_permission_grant WHERE user_id = :id ORDER BY 1").param("id", id).query(String.class).list();
        List<ActivityRow> activity = me.can(Perm.EMPLOYEE_VIEW_ALL) ? jdbc.sql("""
                SELECT type AS action, entity_type, entity_id::text, occurred_at FROM activity_event WHERE actor_user_id = :id
                ORDER BY occurred_at DESC LIMIT 20""").param("id", id)
                .query((rs, n) -> new ActivityRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant())).list() : List.of();
        record Perf(long done, long onTime) { }
        Perf perf = jdbc.sql("""
                SELECT count(*), count(*) FILTER (WHERE due_date IS NULL OR (completed_at AT TIME ZONE 'Asia/Karachi')::date <= due_date)
                FROM task WHERE assignee_id = :id AND status = 'DONE' AND completed_at > now() - interval '30 days'""")
                .param("id", id).query((rs, n) -> new Perf(rs.getLong(1), rs.getLong(2))).single();
        return new EmployeeDetail(row, projects, grants, activity, perf.done(), perf.onTime(), attachments(id));
    }

    // ---- attachments (C-35) ------------------------------------------------------------------------
    // Contracts, offer letters, certificates. CNIC and IBAN must not be collected in V1 (owner rule); the server cannot
    // read file contents, so the upload screen states the rule and every upload is audited with its file name.

    @PostMapping(value = "/{id}/attachments", consumes = "multipart/form-data")
    @PreAuthorize(Perm.HAS + Perm.EMPLOYEE_ACCOUNT_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    List<Attachment> uploadAttachment(@PathVariable UUID id, @RequestPart("file") MultipartFile file) throws IOException {
        reload(id);
        StoredFile f;
        try (var in = file.getInputStream()) {
            f = files.store(new FileStore.Upload(file.getOriginalFilename(), in, FileCategory.EMPLOYEE_ATTACHMENT, "employee", id));
        }
        audit.record("EMPLOYEE_ATTACHMENT_UPLOADED", "app_user", id, null, Map.of("fileId", f.id().toString(), "name", f.originalFilename()));
        return attachments(id);
    }

    @GetMapping("/{id}/attachments/{fileId}")
    ResponseEntity<InputStreamResource> downloadAttachment(@PathVariable UUID id, @PathVariable UUID fileId) {
        CurrentUser me = CurrentUsers.require();
        if (!me.can(Perm.EMPLOYEE_VIEW_ALL) && !me.id().equals(id)) throw ApiException.notFound("Employee");
        StoredFile f = attachment(id, fileId);
        return FileResponses.attachment(f, files.open(f.id()));
    }

    @DeleteMapping("/{id}/attachments/{fileId}")
    @PreAuthorize(Perm.HAS + Perm.EMPLOYEE_ACCOUNT_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void deleteAttachment(@PathVariable UUID id, @PathVariable UUID fileId) {
        StoredFile f = attachment(id, fileId);
        files.delete(f.id());
        audit.record("EMPLOYEE_ATTACHMENT_DELETED", "app_user", id, Map.of("fileId", fileId.toString(), "name", f.originalFilename()), null);
    }

    private List<Attachment> attachments(UUID id) {
        return files.forOwner("employee", id).stream().filter(f -> f.category() == FileCategory.EMPLOYEE_ATTACHMENT)
                .map(f -> new Attachment(f.id(), f.originalFilename(), f.contentType(), f.sizeBytes(), f.createdAt())).toList();
    }

    private StoredFile attachment(UUID employeeId, UUID fileId) {
        return files.find(fileId).filter(f -> f.category() == FileCategory.EMPLOYEE_ATTACHMENT && "employee".equals(f.ownerEntityType())
                && employeeId.equals(f.ownerEntityId())).orElseThrow(() -> ApiException.notFound("Attachment"));
    }

    @PostMapping("/invitations")
    @PreAuthorize(Perm.HAS + Perm.EMPLOYEE_ACCOUNT_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    EmployeeRow invite(@Valid @RequestBody InviteRequest b) {
        CurrentUser me = CurrentUsers.require();
        // Setting Executive access is Founder-only (ACCESS_MANAGE, C-34); inviting someone straight in at that level is the same act.
        if (b.accessLevel() != AccessLevel.STANDARD && !me.can(Perm.ACCESS_MANAGE)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FOUNDER_ONLY", "Only the Founder can give Executive access.");
        }
        UUID actor = me.id();
        UUID id = accounts.invite(new AccountAdministration.NewAccount(b.email(), b.fullName(), Role.EMPLOYEE, b.accessLevel()), actor);
        accounts.updateName(id, b.fullName(), b.phone());
        jdbc.sql("""
                INSERT INTO employee_profile (user_id, employee_code, designation, department_id, joining_date, employment_type)
                VALUES (:id, :code, :designation, :dept, :joined, :type)""")
                .param("id", id).param("code", settings.nextNumber("EMPLOYEE")).param("designation", b.designation()).param("dept", b.departmentId())
                .param("joined", b.joiningDate()).param("type", b.employmentType() == null ? "FULL_TIME" : b.employmentType()).update();
        return reload(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize(Perm.HAS + Perm.EMPLOYEE_ACCOUNT_MANAGE + Perm.END)
    @Transactional
    EmployeeRow update(@PathVariable UUID id, @Valid @RequestBody ProfileUpdate b) {
        reload(id);
        accounts.updateName(id, b.fullName(), b.phone());
        int n = jdbc.sql("""
                UPDATE employee_profile SET designation = :designation, department_id = :dept, joining_date = :joined,
                  employment_status = COALESCE(:es, employment_status), employment_type = COALESCE(:et, employment_type), notes = :notes, version = version + 1
                WHERE user_id = :id""").param("designation", b.designation()).param("dept", b.departmentId()).param("joined", b.joiningDate())
                .param("es", b.employmentStatus()).param("et", b.employmentType()).param("notes", b.notes()).param("id", id).update();
        if (n == 0) {
            jdbc.sql("INSERT INTO employee_profile (user_id, employee_code, designation, department_id, joining_date) VALUES (:id, :code, :designation, :dept, :joined)")
                    .param("id", id).param("code", settings.nextNumber("EMPLOYEE")).param("designation", b.designation()).param("dept", b.departmentId())
                    .param("joined", b.joiningDate()).update();
        }
        audit.record("EMPLOYEE_PROFILE_UPDATED", "app_user", id, null, Map.of("designation", b.designation()));
        return reload(id);
    }

    @PatchMapping("/{id}/access-level")
    @PreAuthorize(Perm.HAS + Perm.ACCESS_MANAGE + Perm.END)
    @Transactional
    EmployeeRow accessLevel(@PathVariable UUID id, @Valid @RequestBody AccessLevelRequest b) {
        accounts.changeAccessLevel(id, b.accessLevel(), CurrentUsers.require().id());
        return reload(id);
    }

    @PutMapping("/{id}/permission-grants")
    @PreAuthorize(Perm.HAS + Perm.ACCESS_MANAGE + Perm.END)
    @Transactional
    List<String> grants(@PathVariable UUID id, @Valid @RequestBody GrantsRequest b) {
        accounts.setGrants(id, b.permissions(), CurrentUsers.require().id());
        return jdbc.sql("SELECT permission_code FROM user_permission_grant WHERE user_id = :id ORDER BY 1").param("id", id).query(String.class).list();
    }

    @PostMapping("/{id}/suspend")
    @PreAuthorize(Perm.HAS + Perm.EMPLOYEE_ACCOUNT_MANAGE + Perm.END)
    @Transactional
    EmployeeRow suspend(@PathVariable UUID id, @Valid @RequestBody(required = false) SuspendRequest b) {
        reload(id);
        accounts.suspend(id, CurrentUsers.require().id(), b == null ? null : b.reason());
        return reload(id);
    }

    @PostMapping("/{id}/reactivate")
    @PreAuthorize(Perm.HAS + Perm.EMPLOYEE_ACCOUNT_MANAGE + Perm.END)
    @Transactional
    EmployeeRow reactivate(@PathVariable UUID id) {
        reload(id);
        accounts.reactivate(id, CurrentUsers.require().id());
        return reload(id);
    }

    @PostMapping("/{id}/reinvite")
    @PreAuthorize(Perm.HAS + Perm.EMPLOYEE_ACCOUNT_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void reinvite(@PathVariable UUID id) {
        reload(id);
        accounts.reinvite(id, CurrentUsers.require().id());
    }

    private EmployeeRow reload(UUID id) {
        return jdbc.sql(SELECT + " WHERE u.id = :id AND u.role = 'EMPLOYEE'").param("id", id).query(EmployeeController::row)
                .optional().orElseThrow(() -> ApiException.notFound("Employee"));
    }

    static EmployeeRow row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new EmployeeRow(Db.uuid(rs, "id"), rs.getString("full_name"), rs.getString("email"), rs.getString("phone"), rs.getString("employee_code"),
                rs.getString("designation"), Db.uuid(rs, "department_id"), rs.getString("department"), rs.getString("status"), rs.getString("access_level"),
                rs.getString("employment_status"), rs.getString("employment_type"), Db.date(rs, "joining_date"), rs.getLong("open_tasks"),
                rs.getLong("overdue_tasks"), rs.getLong("active_projects"), Db.instant(rs, "last_login_at"));
    }
}
