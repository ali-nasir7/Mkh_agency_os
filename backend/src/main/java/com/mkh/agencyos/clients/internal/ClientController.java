package com.mkh.agencyos.clients.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.clients.ClientsApi;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.web.Csv;
import com.mkh.agencyos.common.web.PageResponse;
import com.mkh.agencyos.files.FileCategory;
import com.mkh.agencyos.files.FileResponses;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.files.StoredFile;
import org.springframework.core.io.InputStreamResource;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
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

/** Client management (MP §6.E). Standard employees read only clients related to their work. */
@RestController
@RequestMapping("/api/v1/clients")
class ClientController {

    record ClientRow(UUID id, String clientCode, String name, String company, String email, String phone, String country, String defaultCurrency,
                     String status, long portalAccounts, long activeProjects, long activeRetainers,
                     BigDecimal outstandingPkr, Instant createdAt, int version) { }
    record ClientDetail(ClientRow client, String addressLine1, String addressLine2, String city, String postalCode, String taxNumber, String taxLabel,
                        UUID sourceLeadId, List<Ref> projects, List<InvoiceRef> invoices, List<Ref> retainers, List<PaymentRef> payments, List<Note> notes,
                        List<Document> documents, List<PortalAccount> portalAccounts) { }
    record Document(UUID id, String fileName, String contentType, long sizeBytes, String uploadedBy, Instant uploadedAt, boolean sharedWithClient) { }
    record PortalAccount(UUID id, String fullName, String email, String status, Instant lastLoginAt) { }
    record SharingRequest(boolean shared) { }
    record Ref(UUID id, String code, String name, String status) { }
    record InvoiceRef(UUID id, String number, String status, LocalDate issueDate, LocalDate dueDate, String currency, BigDecimal total, BigDecimal balanceDue) { }
    record PaymentRef(UUID id, String invoiceNumber, LocalDate paymentDate, String currency, BigDecimal amount, String method, boolean voided) { }
    record Note(UUID id, String authorName, String body, Instant createdAt) { }
    record ClientWrite(@NotBlank @Size(max = 160) String name, @Size(max = 160) String company, @Email @Size(max = 254) String email,
                       @Size(max = 40) String phone, @Size(max = 80) String country, @Size(max = 160) String addressLine1, @Size(max = 160) String addressLine2,
                       @Size(max = 80) String city, @Size(max = 20) String postalCode, @Size(max = 60) String taxNumber, @Size(max = 40) String taxLabel,
                       @Pattern(regexp = "PKR|USD|CAD|AED") String defaultCurrency, @Pattern(regexp = "ACTIVE|INACTIVE") String status, int version) { }
    record NoteWrite(@NotBlank @Size(max = 10000) String body) { }

    private static final String SELECT = """
            SELECT c.*,
              (SELECT count(*) FROM growth_partner_profile g WHERE g.client_id = c.id) AS portal_accounts,
              (SELECT count(*) FROM project p WHERE p.client_id = c.id AND p.status IN ('PLANNING','ACTIVE','ON_HOLD','IN_REVIEW')) AS active_projects,
              (SELECT count(*) FROM retainer r WHERE r.client_id = c.id AND r.status = 'ACTIVE') AS active_retainers,
              (SELECT COALESCE(sum(round(i.balance_due * COALESCE(i.exchange_rate_to_pkr_at_issue, 1), 2)), 0) FROM invoice i
                 WHERE i.client_id = c.id AND i.status IN ('ISSUED','PARTIALLY_PAID','OVERDUE')) AS outstanding_pkr
            FROM client c
            """;
    /** Rows a Standard employee may see: clients of their projects or of leads assigned to them. */
    private static final String RELATED = """
            (c.id IN (SELECT p.client_id FROM project p JOIN project_member m ON m.project_id = p.id WHERE m.user_id = :me)
             OR c.source_lead_id IN (SELECT id FROM lead WHERE assigned_employee_id = :me))""";

    private final JdbcClient jdbc;
    private final ClientsApi clients;
    private final AuditTrail audit;

    private final FileStore files;

    ClientController(JdbcClient jdbc, ClientsApi clients, AuditTrail audit, FileStore files) {
        this.jdbc = jdbc; this.clients = clients; this.audit = audit; this.files = files;
    }

    @GetMapping
    PageResponse<ClientRow> list(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
                                 @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
                                 @RequestParam(defaultValue = "name") String sort) {
        CurrentUser me = CurrentUsers.require();
        boolean all = me.can(Perm.CLIENT_MANAGE) || me.can(Perm.FINANCE_VIEW);
        if (!all && !me.can(Perm.CLIENT_VIEW_RELATED)) throw ApiException.forbidden();
        int s = Math.clamp(size, 1, 100);
        String order = switch (sort) { case "createdAt" -> "c.created_at DESC"; case "code" -> "c.client_code"; default -> "c.name"; };
        String where = " WHERE (CAST(:q AS text) IS NULL OR c.name ILIKE :q OR c.company ILIKE :q OR c.email ILIKE :q OR c.client_code ILIKE :q)"
                + " AND (CAST(:status AS text) IS NULL OR c.status = :status)" + (all ? "" : " AND " + RELATED);
        long total = jdbc.sql("SELECT count(*) FROM client c" + where).param("q", Db.like(q)).param("status", status).param("me", me.id()).query(Long.class).single();
        List<ClientRow> rows = jdbc.sql(SELECT + where + " ORDER BY " + order + " LIMIT :lim OFFSET :off").param("q", Db.like(q)).param("status", status)
                .param("me", me.id()).param("lim", s).param("off", (long) page * s).query(ClientController::row).list();
        return new PageResponse<>(rows, page, s, total, (int) Math.ceil(total / (double) s));
    }

    @GetMapping("/options")
    @PreAuthorize("hasAnyAuthority('" + Perm.CLIENT_MANAGE + "','" + Perm.PROJECT_MANAGE_ALL + "','" + Perm.FINANCE_VIEW + "')")
    List<Ref> options() {
        return jdbc.sql("SELECT id, client_code, COALESCE(company || ' (' || name || ')', name), status FROM client WHERE status = 'ACTIVE' ORDER BY COALESCE(company, name)")
                .query((rs, n) -> new Ref(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4))).list();
    }

    @GetMapping("/{id}")
    ClientDetail detail(@PathVariable UUID id) {
        CurrentUser me = CurrentUsers.require();
        boolean all = me.can(Perm.CLIENT_MANAGE) || me.can(Perm.FINANCE_VIEW);
        if (!all && !me.can(Perm.CLIENT_VIEW_RELATED)) throw ApiException.forbidden();
        var c = jdbc.sql(SELECT + " WHERE c.id = :id" + (all ? "" : " AND " + RELATED)).param("id", id).param("me", me.id())
                .query((rs, n) -> Map.entry(row(rs, n), new String[] {rs.getString("address_line1"), rs.getString("address_line2"), rs.getString("city"),
                        rs.getString("postal_code"), rs.getString("tax_number"), rs.getString("tax_label"), rs.getString("source_lead_id")}))
                .optional().orElseThrow(() -> ApiException.notFound("Client"));
        List<Ref> projects = jdbc.sql("SELECT id, project_code, name, status FROM project WHERE client_id = :id ORDER BY created_at DESC").param("id", id)
                .query((rs, n) -> new Ref(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4))).list();
        boolean finance = me.can(Perm.FINANCE_VIEW);
        List<InvoiceRef> invoices = !finance ? List.of() : jdbc.sql("""
                SELECT id, number, status, issue_date, due_date, currency, total, balance_due FROM invoice WHERE client_id = :id ORDER BY created_at DESC""")
                .param("id", id).query((rs, n) -> new InvoiceRef(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), Db.date(rs, "issue_date"),
                        Db.date(rs, "due_date"), rs.getString(6), rs.getBigDecimal(7), rs.getBigDecimal(8))).list();
        List<Ref> retainers = !finance ? List.of() : jdbc.sql("SELECT id, retainer_code, title, status FROM retainer WHERE client_id = :id ORDER BY created_at DESC")
                .param("id", id).query((rs, n) -> new Ref(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4))).list();
        List<PaymentRef> payments = !finance ? List.of() : jdbc.sql("""
                SELECT p.id, i.number, p.payment_date, p.currency, p.amount, p.method, p.voided_at IS NOT NULL AS voided
                FROM payment p JOIN invoice i ON i.id = p.invoice_id WHERE i.client_id = :id ORDER BY p.payment_date DESC""")
                .param("id", id).query((rs, n) -> new PaymentRef(rs.getObject(1, UUID.class), rs.getString(2), Db.date(rs, "payment_date"), rs.getString(4),
                        rs.getBigDecimal(5), rs.getString(6), rs.getBoolean(7))).list();
        List<Note> notes = jdbc.sql("""
                SELECT n.id, u.full_name, n.body, n.created_at FROM client_note n JOIN app_user u ON u.id = n.author_id WHERE n.client_id = :id ORDER BY n.created_at DESC""")
                .param("id", id).query((rs, n) -> new Note(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant())).list();
        List<Document> documents = jdbc.sql("""
                SELECT f.id, f.original_filename, f.content_type, f.size_bytes, u.full_name, f.created_at, f.client_visible FROM uploaded_file f
                LEFT JOIN app_user u ON u.id = f.uploaded_by
                WHERE f.owner_entity_type = 'client' AND f.owner_entity_id = :id AND f.category = 'CLIENT_DOCUMENT' AND f.deleted_at IS NULL
                ORDER BY f.created_at DESC""").param("id", id)
                .query((rs, n) -> new Document(Db.uuid(rs, "id"), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getString(5), Db.instant(rs, "created_at"),
                        rs.getBoolean(7))).list();
        List<PortalAccount> portal = !(me.can(Perm.GROWTH_PARTNER_MANAGE) || me.can(Perm.CLIENT_MANAGE)) ? List.of() : jdbc.sql("""
                SELECT u.id, u.full_name, u.email, u.status, u.last_login_at FROM growth_partner_profile g JOIN app_user u ON u.id = g.user_id
                WHERE g.client_id = :id ORDER BY u.full_name""").param("id", id)
                .query((rs, n) -> new PortalAccount(Db.uuid(rs, "id"), rs.getString(2), rs.getString(3), rs.getString(4), Db.instant(rs, "last_login_at"))).list();
        String[] x = c.getValue();
        return new ClientDetail(c.getKey(), x[0], x[1], x[2], x[3], x[4], x[5], x[6] == null ? null : UUID.fromString(x[6]), projects, invoices, retainers, payments, notes,
                documents, portal);
    }

    // ---- client documents (C-35): contracts, briefs, brand files; shared with the client's portal only when chosen ----

    @PostMapping(value = "/{id}/documents", consumes = "multipart/form-data")
    @PreAuthorize(Perm.HAS + Perm.CLIENT_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    StoredFile uploadDocument(@PathVariable UUID id, @RequestPart("file") MultipartFile file, @RequestParam(defaultValue = "false") boolean shared) throws java.io.IOException {
        clients.find(id).orElseThrow(() -> ApiException.notFound("Client"));
        StoredFile f;
        try (var in = file.getInputStream()) {
            f = files.store(new FileStore.Upload(file.getOriginalFilename(), in, FileCategory.CLIENT_DOCUMENT, "client", id));
        }
        if (shared) files.setClientVisible(f.id(), true);
        audit.activity("client", id, "DOCUMENT_UPLOADED", Map.of("fileId", f.id().toString(), "name", f.originalFilename(), "shared", shared));
        return files.find(f.id()).orElseThrow();
    }

    @PostMapping("/{id}/documents/{fileId}/sharing")
    @PreAuthorize(Perm.HAS + Perm.CLIENT_MANAGE + Perm.END)
    @Transactional
    void share(@PathVariable UUID id, @PathVariable UUID fileId, @RequestBody SharingRequest b) {
        StoredFile f = document(id, fileId);
        files.setClientVisible(f.id(), b.shared());
        audit.record(b.shared() ? "CLIENT_DOCUMENT_SHARED" : "CLIENT_DOCUMENT_UNSHARED", "client", id, null, Map.of("fileId", fileId.toString()));
    }

    @DeleteMapping("/{id}/documents/{fileId}")
    @PreAuthorize(Perm.HAS + Perm.CLIENT_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void deleteDocument(@PathVariable UUID id, @PathVariable UUID fileId) {
        StoredFile f = document(id, fileId);
        files.delete(f.id());
        audit.record("CLIENT_DOCUMENT_DELETED", "client", id, Map.of("fileId", fileId.toString(), "name", f.originalFilename()), null);
    }

    /** Download for anyone who may open the client (same scope as the detail view). */
    @GetMapping("/{id}/documents/{fileId}")
    ResponseEntity<InputStreamResource> downloadDocument(@PathVariable UUID id, @PathVariable UUID fileId) {
        detail(id);
        StoredFile f = document(id, fileId);
        return FileResponses.attachment(f, files.open(f.id()));
    }

    private StoredFile document(UUID clientId, UUID fileId) {
        return files.find(fileId).filter(f -> f.category() == FileCategory.CLIENT_DOCUMENT && "client".equals(f.ownerEntityType()) && clientId.equals(f.ownerEntityId()))
                .orElseThrow(() -> ApiException.notFound("Document"));
    }

    @PostMapping
    @PreAuthorize(Perm.HAS + Perm.CLIENT_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    ClientDetail create(@Valid @RequestBody ClientWrite b) {
        UUID id = clients.create(new ClientsApi.NewClient(b.name(), b.company(), b.email(), b.phone(), b.country(), b.defaultCurrency(), null));
        writeDetails(id, b);
        return detail(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize(Perm.HAS + Perm.CLIENT_MANAGE + Perm.END)
    @Transactional
    ClientDetail update(@PathVariable UUID id, @Valid @RequestBody ClientWrite b) {
        Db.requireUpdated(jdbc.sql("""
                UPDATE client SET name = :name, company = :company, email = :email, phone = :phone, country = :country,
                  default_currency = COALESCE(:cur, default_currency), status = COALESCE(:status, status), version = version + 1
                WHERE id = :id AND version = :v""")
                .param("name", b.name().trim()).param("company", ClientService.blank(b.company())).param("email", ClientService.blank(b.email()))
                .param("phone", ClientService.blank(b.phone())).param("country", ClientService.blank(b.country())).param("cur", b.defaultCurrency())
                .param("status", b.status()).param("id", id).param("v", b.version()).update());
        writeDetails(id, b);
        audit.activity("client", id, "UPDATED", Map.of());
        return detail(id);
    }

    @PostMapping("/{id}/notes")
    @PreAuthorize(Perm.HAS + Perm.CLIENT_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void addNote(@PathVariable UUID id, @Valid @RequestBody NoteWrite b) {
        clients.find(id).orElseThrow(() -> ApiException.notFound("Client"));
        jdbc.sql("INSERT INTO client_note (id, client_id, author_id, body) VALUES (:id, :c, :a, :b)")
                .param("id", Ids.newId()).param("c", id).param("a", CurrentUsers.require().id()).param("b", b.body().trim()).update();
    }

    @GetMapping("/export")
    @PreAuthorize(Perm.HAS + Perm.CLIENT_MANAGE + Perm.END)
    ResponseEntity<byte[]> export(@RequestParam(required = false) String q, @RequestParam(required = false) String status) {
        List<ClientRow> rows = jdbc.sql(SELECT + " WHERE (CAST(:q AS text) IS NULL OR c.name ILIKE :q OR c.company ILIKE :q) AND (CAST(:status AS text) IS NULL OR c.status = :status) ORDER BY c.name LIMIT 50000")
                .param("q", Db.like(q)).param("status", status).query(ClientController::row).list();
        audit.record("CLIENTS_EXPORTED", "client", null, null, Map.of("rows", rows.size()));
        return Csv.download("clients.csv", List.of("Code", "Name", "Company", "Email", "Phone", "Country", "Currency", "Status", "Portal accounts", "Outstanding PKR"),
                rows.stream().map(r -> List.<Object>of(r.clientCode(), r.name(), n(r.company()), n(r.email()), n(r.phone()), n(r.country()), r.defaultCurrency(),
                        r.status(), r.portalAccounts(), r.outstandingPkr())).toList());
    }

    private void writeDetails(UUID id, ClientWrite b) {
        jdbc.sql("""
                UPDATE client SET address_line1 = :a1, address_line2 = :a2, city = :city, postal_code = :pc, tax_number = :tax, tax_label = :tl WHERE id = :id""")
                .param("a1", ClientService.blank(b.addressLine1())).param("a2", ClientService.blank(b.addressLine2())).param("city", ClientService.blank(b.city()))
                .param("pc", ClientService.blank(b.postalCode())).param("tax", ClientService.blank(b.taxNumber())).param("tl", ClientService.blank(b.taxLabel()))
                .param("id", id).update();
    }

    private static Object n(Object o) { return o == null ? "" : o; }

    static ClientRow row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new ClientRow(Db.uuid(rs, "id"), rs.getString("client_code"), rs.getString("name"), rs.getString("company"), rs.getString("email"),
                rs.getString("phone"), rs.getString("country"), rs.getString("default_currency"), rs.getString("status"), rs.getLong("portal_accounts"),
                rs.getLong("active_projects"), rs.getLong("active_retainers"), rs.getBigDecimal("outstanding_pkr"),
                Db.instant(rs, "created_at"), rs.getInt("version"));
    }
}
