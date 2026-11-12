package com.mkh.agencyos.leads.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.web.Csv;
import com.mkh.agencyos.common.web.PageResponse;
import com.mkh.agencyos.notifications.InAppNotifications;
import com.mkh.agencyos.users.UserDirectory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Leads (MP §6.D). Scope: LEAD_MANAGE_ALL sees all; LEAD_WORK_ASSIGNED sees leads assigned to the caller.
 * Growth Partners are clients (C-33) and have no access to leads.
 */
@RestController
@RequestMapping("/api/v1/leads")
class LeadController {

    record LeadRow(UUID id, String name, String company, String email, String phone, String country, String industry, UUID requiredServiceId,
                   String requiredService, BigDecimal estimatedBudget, String budgetCurrency, UUID leadSourceId, String leadSource, UUID assignedEmployeeId,
                   String assignedEmployee, String status, String priority, Instant followUpAt,
                   String lostReason, UUID convertedClientId, UUID duplicateOfLeadId, Instant createdAt, int version) { }
    record HistoryRow(String fromStatus, String toStatus, String changedBy, Instant changedAt, String note) { }
    record NoteRow(UUID id, String author, String body, Instant createdAt) { }
    record ActivityRow(String type, String actor, Instant occurredAt, Map<String, Object> payload) { }
    record LeadDetail(LeadRow lead, List<NoteRow> notes, List<HistoryRow> history, List<ActivityRow> activity, List<LeadService.Duplicate> possibleDuplicates) { }
    record LeadWrite(@NotBlank @Size(max = 160) String name, @Size(max = 160) String company, @Email @Size(max = 254) String email,
                     @Size(max = 40) String phone, @Size(max = 80) String country, @Size(max = 80) String industry, UUID requiredServiceId,
                     @DecimalMin("0") BigDecimal estimatedBudget, @Pattern(regexp = "PKR|USD|CAD|AED") String budgetCurrency, UUID leadSourceId,
                     UUID assignedEmployeeId, @Pattern(regexp = "LOW|MEDIUM|HIGH|URGENT") String priority, Instant followUpAt,
                     @Size(max = 10000) String note, boolean allowDuplicate, Integer version) { }
    record StatusChange(@NotNull @Pattern(regexp = "NEW|CONTACTED|QUALIFIED|PROPOSAL_SENT|NEGOTIATION|WON|LOST") String status,
                        @Size(max = 300) String note, @Size(max = 300) String lostReason, Integer version) { }
    record Assign(UUID employeeId) { }
    record NoteWrite(@NotBlank @Size(max = 10000) String body) { }
    record FollowUp(Instant followUpAt) { }
    record Convert(@Pattern(regexp = "PKR|USD|CAD|AED") String currency) { }
    record Converted(UUID clientId) { }
    record BoardColumn(String status, long count, List<LeadRow> leads) { }

    static final Map<String, String> SORTS = Map.of("name", "l.name", "createdAt", "l.created_at", "followUpAt", "l.follow_up_at",
            "priority", "CASE l.priority WHEN 'URGENT' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 ELSE 3 END", "status", "l.status",
            "estimatedBudget", "l.estimated_budget");

    static final String SELECT = """
            SELECT l.*, s.name AS service_name, ls.name AS source_name, ae.full_name AS assigned_name
            FROM lead l LEFT JOIN service s ON s.id = l.required_service_id LEFT JOIN lead_source ls ON ls.id = l.lead_source_id
            LEFT JOIN app_user ae ON ae.id = l.assigned_employee_id
            """;

    private final JdbcClient jdbc;
    private final LeadService leads;
    private final AuditTrail audit;
    private final UserDirectory users;
    private final InAppNotifications notifications;

    LeadController(JdbcClient jdbc, LeadService leads, AuditTrail audit, UserDirectory users, InAppNotifications notifications) {
        this.jdbc = jdbc; this.leads = leads; this.audit = audit; this.users = users; this.notifications = notifications;
    }

    private enum Scope { ALL, ASSIGNED }

    private static Scope scope(CurrentUser me) {
        if (me.can(Perm.LEAD_MANAGE_ALL)) return Scope.ALL;
        if (me.can(Perm.LEAD_WORK_ASSIGNED)) return Scope.ASSIGNED;
        throw ApiException.forbidden();
    }

    private static String scopeSql(Scope s) {
        return switch (s) {
            case ALL -> "";
            case ASSIGNED -> " AND l.assigned_employee_id = :me";
        };
    }

    @GetMapping
    PageResponse<LeadRow> list(@RequestParam(required = false) String q, @RequestParam(required = false) List<String> status,
                               @RequestParam(required = false) UUID assignedEmployeeId,
                               @RequestParam(required = false) UUID leadSourceId, @RequestParam(required = false) String priority,
                               @RequestParam(required = false) Instant createdFrom, @RequestParam(required = false) Instant createdTo,
                               @RequestParam(required = false) Boolean followUpDue, @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "25") int size, @RequestParam(defaultValue = "createdAt,desc") String sort) {
        CurrentUser me = CurrentUsers.require();
        Scope sc = scope(me);
        int s = Math.clamp(size, 1, 100);
        String[] sp = sort.split(",");
        String order = SORTS.get(sp[0]);
        if (order == null) throw ApiException.field("sort", "Sorting by '" + sp[0] + "' is not supported.");
        order += (sp.length > 1 && sp[1].equalsIgnoreCase("desc") ? " DESC NULLS LAST" : " ASC NULLS LAST") + ", l.id";
        Filter f = new Filter(q, status, assignedEmployeeId, leadSourceId, priority, createdFrom, createdTo, followUpDue);
        String where = f.where() + scopeSql(sc);
        long total = f.bind(jdbc.sql("SELECT count(*) FROM lead l" + where), me).query(Long.class).single();
        List<LeadRow> rows = f.bind(jdbc.sql(SELECT + where + " ORDER BY " + order + " LIMIT :lim OFFSET :off"), me)
                .param("lim", s).param("off", (long) page * s).query((rs, n) -> row(rs, sc)).list();
        return new PageResponse<>(rows, page, s, total, (int) Math.ceil(total / (double) s));
    }

    /** Kanban: each pipeline column with its count and the 50 most recent leads. */
    @GetMapping("/board")
    List<BoardColumn> board(@RequestParam(required = false) String q, @RequestParam(required = false) UUID assignedEmployeeId) {
        CurrentUser me = CurrentUsers.require();
        Scope sc = scope(me);
        List<BoardColumn> cols = new ArrayList<>();
        for (LeadService.Status st : LeadService.Status.values()) {
            Filter f = new Filter(q, List.of(st.name()), assignedEmployeeId, null, null, null, null, null);
            String where = f.where() + scopeSql(sc);
            long count = f.bind(jdbc.sql("SELECT count(*) FROM lead l" + where), me).query(Long.class).single();
            List<LeadRow> rows = f.bind(jdbc.sql(SELECT + where + " ORDER BY l.updated_at DESC LIMIT 50"), me).query((rs, n) -> row(rs, sc)).list();
            cols.add(new BoardColumn(st.name(), count, rows));
        }
        return cols;
    }

    @GetMapping("/{id}")
    LeadDetail detail(@PathVariable UUID id) {
        CurrentUser me = CurrentUsers.require();
        Scope sc = scope(me);
        LeadRow lead = jdbc.sql(SELECT + " WHERE l.id = :id" + scopeSql(sc)).param("id", id).param("me", me.id()).query((rs, n) -> row(rs, sc)).optional()
                .orElseThrow(() -> ApiException.notFound("Lead"));
        List<HistoryRow> history = jdbc.sql("""
                SELECT h.from_status, h.to_status, u.full_name, h.changed_at, h.note FROM lead_status_history h LEFT JOIN app_user u ON u.id = h.changed_by
                WHERE h.lead_id = :id ORDER BY h.changed_at DESC""").param("id", id)
                .query((rs, n) -> new HistoryRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant(),
                        rs.getString(5))).list();
        List<NoteRow> notes = jdbc.sql("SELECT n.id, u.full_name, n.body, n.created_at FROM lead_note n JOIN app_user u ON u.id = n.author_id WHERE n.lead_id = :id ORDER BY n.created_at DESC")
                .param("id", id).query((rs, n) -> new NoteRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant())).list();
        List<ActivityRow> activity = jdbc.sql("""
                SELECT a.type, u.full_name, a.occurred_at, a.payload::text FROM activity_event a LEFT JOIN app_user u ON u.id = a.actor_user_id
                WHERE a.entity_type = 'lead' AND a.entity_id = :id ORDER BY a.occurred_at DESC LIMIT 100""").param("id", id)
                .query((rs, n) -> new ActivityRow(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant(), Map.of("raw", rs.getString(4)))).list();
        return new LeadDetail(lead, notes, history, activity, leads.findDuplicates(lead.email(), lead.phone(), lead.company(), lead.name(), id));
    }

    @GetMapping("/duplicates")
    @PreAuthorize("hasAnyAuthority('" + Perm.LEAD_MANAGE_ALL + "','" + Perm.LEAD_WORK_ASSIGNED + "')")
    List<LeadService.Duplicate> duplicates(@RequestParam(required = false) String email, @RequestParam(required = false) String phone,
                                           @RequestParam(required = false) String company, @RequestParam(required = false) String name) {
        return leads.findDuplicates(email, phone, company, name, null);
    }

    @PostMapping
    @PreAuthorize(Perm.HAS + Perm.LEAD_MANAGE_ALL + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    LeadDetail create(@Valid @RequestBody LeadWrite b) {
        List<LeadService.Duplicate> dups = leads.findDuplicates(b.email(), b.phone(), b.company(), b.name(), null);
        if (!dups.isEmpty() && !b.allowDuplicate()) {
            throw ApiException.conflict("POSSIBLE_DUPLICATE", "A similar lead already exists: " + dups.getFirst().name() + " (" + dups.getFirst().reason() + "). Open it, or save anyway.");
        }
        if (b.assignedEmployeeId() != null) users.requireActiveEmployee(b.assignedEmployeeId());
        UUID id = Ids.newId();
        UUID me = CurrentUsers.require().id();
        jdbc.sql("""
                INSERT INTO lead (id, name, company, email, phone, phone_normalized, country, industry, required_service_id, estimated_budget, budget_currency,
                  lead_source_id, assigned_employee_id, priority, follow_up_at, duplicate_of_lead_id, created_by, submitted_by)
                VALUES (:id, :name, :company, :email, :phone, :pn, :country, :industry, :svc, :budget, :bc, :src, :ae, :prio, :fu, :dup, :me, :me)""")
                .param("id", id).param("name", b.name().trim()).param("company", LeadService.blank(b.company())).param("email", LeadService.blank(b.email()))
                .param("phone", LeadService.blank(b.phone())).param("pn", LeadService.normalisePhone(b.phone())).param("country", LeadService.blank(b.country()))
                .param("industry", LeadService.blank(b.industry())).param("svc", b.requiredServiceId()).param("budget", b.estimatedBudget())
                .param("bc", b.estimatedBudget() == null ? null : (b.budgetCurrency() == null ? "PKR" : b.budgetCurrency())).param("src", b.leadSourceId())
                .param("ae", b.assignedEmployeeId()).param("prio", b.priority() == null ? "MEDIUM" : b.priority())
                .param("fu", ts(b.followUpAt())).param("dup", dups.isEmpty() ? null : dups.getFirst().id()).param("me", me).update();
        leads.history(id, null, "NEW", "Created");
        if (b.note() != null && !b.note().isBlank()) addNoteInternal(id, b.note(), me);
        if (b.assignedEmployeeId() != null && !b.assignedEmployeeId().equals(me)) notifyAssigned(id, b.assignedEmployeeId(), b.name());
        return detail(id);
    }

    @PutMapping("/{id}")
    @Transactional
    LeadDetail update(@PathVariable UUID id, @Valid @RequestBody LeadWrite b) {
        CurrentUser me = CurrentUsers.require();
        Scope sc = scope(me);
        LeadRow current = jdbc.sql(SELECT + " WHERE l.id = :id" + scopeSql(sc)).param("id", id).param("me", me.id()).query((rs, n) -> row(rs, sc))
                .optional().orElseThrow(() -> ApiException.notFound("Lead"));
        // Assigned employees edit contact and qualification fields; assignment is a manager action.
        UUID assigned = sc == Scope.ALL ? b.assignedEmployeeId() : current.assignedEmployeeId();
        if (assigned != null && !assigned.equals(current.assignedEmployeeId())) users.requireActiveEmployee(assigned);
        Db.requireUpdated(jdbc.sql("""
                UPDATE lead SET name = :name, company = :company, email = :email, phone = :phone, phone_normalized = :pn, country = :country, industry = :industry,
                  required_service_id = :svc, estimated_budget = :budget, budget_currency = :bc, lead_source_id = :src, assigned_employee_id = :ae,
                  priority = COALESCE(:prio, priority), follow_up_at = :fu, version = version + 1
                WHERE id = :id AND version = :v""")
                .param("name", b.name().trim()).param("company", LeadService.blank(b.company())).param("email", LeadService.blank(b.email()))
                .param("phone", LeadService.blank(b.phone())).param("pn", LeadService.normalisePhone(b.phone())).param("country", LeadService.blank(b.country()))
                .param("industry", LeadService.blank(b.industry())).param("svc", b.requiredServiceId()).param("budget", b.estimatedBudget())
                .param("bc", b.estimatedBudget() == null ? null : (b.budgetCurrency() == null ? "PKR" : b.budgetCurrency())).param("src", b.leadSourceId())
                .param("ae", assigned).param("prio", b.priority()).param("fu", ts(b.followUpAt())).param("id", id)
                .param("v", b.version() == null ? current.version() : b.version()).update());
        if (assigned != null && !assigned.equals(current.assignedEmployeeId())) {
            audit.activity("lead", id, "ASSIGNED", Map.of("to", assigned.toString()));
            if (!assigned.equals(me.id())) notifyAssigned(id, assigned, b.name());
        }
        return detail(id);
    }

    @PostMapping("/{id}/status")
    @Transactional
    LeadDetail status(@PathVariable UUID id, @Valid @RequestBody StatusChange b) {
        requireWorkable(id);
        leads.changeStatus(id, LeadService.Status.valueOf(b.status()), b.note(), b.lostReason(), b.version());
        return detail(id);
    }

    @PostMapping("/{id}/assign")
    @PreAuthorize(Perm.HAS + Perm.LEAD_MANAGE_ALL + Perm.END)
    @Transactional
    LeadDetail assign(@PathVariable UUID id, @RequestBody Assign b) {
        if (b.employeeId() != null) users.requireActiveEmployee(b.employeeId());
        Db.requireFound(jdbc.sql("UPDATE lead SET assigned_employee_id = :e, version = version + 1 WHERE id = :id").param("e", b.employeeId()).param("id", id).update(), "Lead");
        audit.activity("lead", id, "ASSIGNED", Map.of("to", String.valueOf(b.employeeId())));
        String name = jdbc.sql("SELECT name FROM lead WHERE id = :id").param("id", id).query(String.class).single();
        if (b.employeeId() != null && !b.employeeId().equals(CurrentUsers.require().id())) notifyAssigned(id, b.employeeId(), name);
        return detail(id);
    }

    @PostMapping("/{id}/notes")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void note(@PathVariable UUID id, @Valid @RequestBody NoteWrite b) {
        requireWorkable(id);
        addNoteInternal(id, b.body(), CurrentUsers.require().id());
    }

    @PostMapping("/{id}/follow-up")
    @Transactional
    LeadDetail followUp(@PathVariable UUID id, @RequestBody FollowUp b) {
        requireWorkable(id);
        jdbc.sql("UPDATE lead SET follow_up_at = :fu, version = version + 1 WHERE id = :id").param("fu", ts(b.followUpAt())).param("id", id).update();
        audit.activity("lead", id, "FOLLOW_UP_SET", Map.of("at", String.valueOf(b.followUpAt())));
        return detail(id);
    }

    @PostMapping("/{id}/convert")
    @PreAuthorize(Perm.HAS + Perm.LEAD_MANAGE_ALL + Perm.END)
    @Transactional
    Converted convert(@PathVariable UUID id, @Valid @RequestBody(required = false) Convert b) {
        UUID clientId = leads.convert(id, b == null ? null : b.currency());
        String s = jdbc.sql("SELECT status FROM lead WHERE id = :id").param("id", id).query(String.class).single();
        if (!s.equals("WON")) {
            jdbc.sql("UPDATE lead SET status = 'WON', lost_reason = NULL, version = version + 1 WHERE id = :id").param("id", id).update();
            leads.history(id, s, "WON", "Converted to client");
        }
        return new Converted(clientId);
    }

    @GetMapping("/export")
    @PreAuthorize(Perm.HAS + Perm.LEAD_MANAGE_ALL + Perm.END)
    ResponseEntity<byte[]> export(@RequestParam(required = false) String q, @RequestParam(required = false) List<String> status,
                                  @RequestParam(required = false) UUID assignedEmployeeId,
                                  @RequestParam(required = false) UUID leadSourceId, @RequestParam(required = false) String priority,
                                  @RequestParam(required = false) Instant createdFrom, @RequestParam(required = false) Instant createdTo) {
        CurrentUser me = CurrentUsers.require();
        Filter f = new Filter(q, status, assignedEmployeeId, leadSourceId, priority, createdFrom, createdTo, null);
        List<LeadRow> rows = f.bind(jdbc.sql(SELECT + f.where() + " ORDER BY l.created_at DESC LIMIT 50000"), me).query((rs, n) -> row(rs, Scope.ALL)).list();
        audit.record("LEADS_EXPORTED", "lead", null, null, Map.of("rows", rows.size()));
        return Csv.download("leads.csv", List.of("Name", "Company", "Email", "Phone", "Country", "Industry", "Service", "Budget", "Currency", "Source",
                "Assigned to", "Status", "Priority", "Follow-up", "Created"),
                rows.stream().map(r -> List.<Object>of(r.name(), n(r.company()), n(r.email()), n(r.phone()), n(r.country()), n(r.industry()),
                        n(r.requiredService()), r.estimatedBudget() == null ? "" : r.estimatedBudget(), n(r.budgetCurrency()), n(r.leadSource()),
                        n(r.assignedEmployee()), r.status(), r.priority(), n(r.followUpAt()), r.createdAt())).toList());
    }

    private void requireWorkable(UUID id) {
        CurrentUser me = CurrentUsers.require();
        Scope sc = scope(me);
        boolean ok = jdbc.sql("SELECT count(*) > 0 FROM lead l WHERE l.id = :id" + scopeSql(sc)).param("id", id).param("me", me.id()).query(Boolean.class).single();
        if (!ok) throw ApiException.notFound("Lead");
    }

    private void addNoteInternal(UUID leadId, String body, UUID author) {
        jdbc.sql("INSERT INTO lead_note (id, lead_id, author_id, body) VALUES (:id, :l, :a, :b)")
                .param("id", Ids.newId()).param("l", leadId).param("a", author).param("b", body.trim()).update();
        audit.activity("lead", leadId, "NOTE_ADDED", Map.of());
    }

    private void notifyAssigned(UUID leadId, UUID employeeId, String leadName) {
        notifications.notify(employeeId, "LEAD_ASSIGNED", "Lead assigned to you: " + leadName, null, "/leads/" + leadId, "lead", leadId);
    }

    private static java.sql.Timestamp ts(Instant i) { return i == null ? null : java.sql.Timestamp.from(i); }

    private static Object n(Object o) { return o == null ? "" : o; }

    static LeadRow row(java.sql.ResultSet rs, Scope sc) throws java.sql.SQLException {
        return new LeadRow(Db.uuid(rs, "id"), rs.getString("name"), rs.getString("company"), rs.getString("email"), rs.getString("phone"),
                rs.getString("country"), rs.getString("industry"), Db.uuid(rs, "required_service_id"), rs.getString("service_name"),
                rs.getBigDecimal("estimated_budget"), rs.getString("budget_currency"), Db.uuid(rs, "lead_source_id"),
                rs.getString("source_name"), Db.uuid(rs, "assigned_employee_id"), rs.getString("assigned_name"),
                rs.getString("status"), rs.getString("priority"),
                Db.instant(rs, "follow_up_at"), rs.getString("lost_reason"), Db.uuid(rs, "converted_client_id"),
                Db.uuid(rs, "duplicate_of_lead_id"), Db.instant(rs, "created_at"), rs.getInt("version"));
    }

    /** Shared filter for list, board and export. */
    record Filter(String q, List<String> status, UUID assignedEmployeeId, UUID leadSourceId, String priority,
                  Instant createdFrom, Instant createdTo, Boolean followUpDue) {
        String where() {
            StringBuilder w = new StringBuilder(" WHERE (CAST(:q AS text) IS NULL OR l.name ILIKE :q OR l.company ILIKE :q OR l.email ILIKE :q OR l.phone ILIKE :q)");
            if (status != null && !status.isEmpty()) w.append(" AND l.status IN (:status)");
            w.append(" AND (CAST(:ae AS uuid) IS NULL OR l.assigned_employee_id = :ae)");
            w.append(" AND (CAST(:src AS uuid) IS NULL OR l.lead_source_id = :src) AND (CAST(:prio AS text) IS NULL OR l.priority = :prio)");
            w.append(" AND (CAST(:from AS timestamptz) IS NULL OR l.created_at >= :from) AND (CAST(:to AS timestamptz) IS NULL OR l.created_at < :to)");
            if (Boolean.TRUE.equals(followUpDue)) w.append(" AND l.follow_up_at <= now() AND l.status NOT IN ('WON','LOST')");
            return w.toString();
        }

        JdbcClient.StatementSpec bind(JdbcClient.StatementSpec spec, CurrentUser me) {
            spec = spec.param("q", Db.like(q)).param("ae", assignedEmployeeId).param("src", leadSourceId)
                    .param("prio", priority).param("from", createdFrom == null ? null : java.sql.Timestamp.from(createdFrom))
                    .param("to", createdTo == null ? null : java.sql.Timestamp.from(createdTo)).param("me", me.id());
            if (status != null && !status.isEmpty()) spec = spec.param("status", status);
            return spec;
        }
    }
}
