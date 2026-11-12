package com.mkh.agencyos.growthpartners.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.files.FileResponses;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.files.StoredFile;
import com.mkh.agencyos.growthpartners.PortalScope;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Client portal home (C-33): account information, a dashboard summary and the client-level documents the agency
 * shared. Scoped by {@link PortalScope}; changing name, phone or password goes through the self-service account endpoints.
 */
@RestController
@RequestMapping("/api/v1/portal")
@PreAuthorize("hasAnyAuthority('" + Perm.PORTAL_PROJECT_VIEW + "','" + Perm.PORTAL_BILLING_VIEW + "')")
class PortalAccountController {

    record ClientInfo(String clientCode, String name, String company, String email, String phone, String addressLine1, String addressLine2,
                      String city, String country, String postalCode, String taxLabel, String taxNumber, String defaultCurrency) { }
    record Account(String fullName, String email, String phone, String partnerCode, Instant lastLoginAt, Instant memberSince, ClientInfo client) { }
    record Outstanding(String currency, BigDecimal balanceDue, long invoices) { }
    record Upcoming(UUID projectId, String projectName, String milestone, LocalDate dueDate) { }
    record RecentMessage(UUID projectId, String projectName, String author, boolean fromClient, String body, Instant createdAt) { }
    record Dashboard(long activeProjects, long completedProjects, long openInvoices, long overdueInvoices, List<Outstanding> outstanding,
                     List<Upcoming> upcomingMilestones, List<RecentMessage> recentMessages) { }
    record Document(UUID id, String fileName, String contentType, long sizeBytes, Instant sharedAt) { }

    private final JdbcClient jdbc;
    private final PortalScope scope;
    private final FileStore files;

    PortalAccountController(JdbcClient jdbc, PortalScope scope, FileStore files) {
        this.jdbc = jdbc; this.scope = scope; this.files = files;
    }

    @GetMapping("/account")
    Account account() {
        UUID client = scope.requireClientId();
        ClientInfo info = jdbc.sql("SELECT * FROM client WHERE id = :c").param("c", client)
                .query((rs, n) -> new ClientInfo(rs.getString("client_code"), rs.getString("name"), rs.getString("company"), rs.getString("email"),
                        rs.getString("phone"), rs.getString("address_line1"), rs.getString("address_line2"), rs.getString("city"), rs.getString("country"),
                        rs.getString("postal_code"), rs.getString("tax_label"), rs.getString("tax_number"), rs.getString("default_currency"))).single();
        return jdbc.sql("""
                SELECT u.full_name, u.email, u.phone, g.partner_code, u.last_login_at, u.created_at FROM app_user u
                JOIN growth_partner_profile g ON g.user_id = u.id WHERE u.id = :me""").param("me", CurrentUsers.require().id())
                .query((rs, n) -> new Account(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), Db.instant(rs, "last_login_at"),
                        Db.instant(rs, "created_at"), info)).single();
    }

    @GetMapping("/dashboard")
    Dashboard dashboard() {
        UUID client = scope.requireClientId();
        long active = count("SELECT count(*) FROM project WHERE client_id = :c AND status NOT IN ('COMPLETED','CANCELLED')", client);
        long completed = count("SELECT count(*) FROM project WHERE client_id = :c AND status = 'COMPLETED'", client);
        long open = count("SELECT count(*) FROM invoice WHERE client_id = :c AND status IN ('ISSUED','PARTIALLY_PAID','OVERDUE')", client);
        long overdue = count("SELECT count(*) FROM invoice WHERE client_id = :c AND status = 'OVERDUE'", client);
        List<Outstanding> outstanding = jdbc.sql("""
                SELECT currency, sum(balance_due), count(*) FROM invoice WHERE client_id = :c AND status IN ('ISSUED','PARTIALLY_PAID','OVERDUE')
                GROUP BY currency ORDER BY currency""").param("c", client)
                .query((rs, n) -> new Outstanding(rs.getString(1), rs.getBigDecimal(2), rs.getLong(3))).list();
        List<Upcoming> upcoming = jdbc.sql("""
                SELECT p.id, p.name, m.title, m.due_date FROM milestone m JOIN project p ON p.id = m.project_id
                WHERE p.client_id = :c AND m.status = 'OPEN' AND p.status NOT IN ('COMPLETED','CANCELLED')
                ORDER BY m.due_date NULLS LAST, m.sort_order LIMIT 5""").param("c", client)
                .query((rs, n) -> new Upcoming(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), Db.date(rs, "due_date"))).list();
        List<RecentMessage> messages = jdbc.sql("""
                SELECT p.id, p.name, u.full_name, (u.role = 'GROWTH_PARTNER') AS from_client, c.body, c.created_at FROM project_comment c
                JOIN project p ON p.id = c.project_id JOIN app_user u ON u.id = c.author_id
                WHERE p.client_id = :c AND c.visibility = 'CLIENT' ORDER BY c.created_at DESC LIMIT 5""").param("c", client)
                .query((rs, n) -> new RecentMessage(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getBoolean(4), rs.getString(5),
                        rs.getTimestamp(6).toInstant())).list();
        return new Dashboard(active, completed, open, overdue, outstanding, upcoming, messages);
    }

    /** Client-level documents the agency shared (contracts, briefs). Unshared client documents are never listed. */
    @GetMapping("/documents")
    List<Document> documents() {
        UUID client = scope.requireClientId();
        return files.forOwner("client", client).stream().filter(StoredFile::clientVisible)
                .map(f -> new Document(f.id(), f.originalFilename(), f.contentType(), f.sizeBytes(), f.createdAt())).toList();
    }

    @GetMapping("/documents/{fileId}")
    ResponseEntity<InputStreamResource> document(@PathVariable UUID fileId) {
        UUID client = scope.requireClientId();
        StoredFile f = files.find(fileId).filter(x -> "client".equals(x.ownerEntityType()) && client.equals(x.ownerEntityId()) && x.clientVisible())
                .orElseThrow(() -> ApiException.notFound("Document"));
        return FileResponses.attachment(f, files.open(fileId));
    }

    private long count(String sql, UUID client) {
        return jdbc.sql(sql).param("c", client).query(Long.class).single();
    }
}
