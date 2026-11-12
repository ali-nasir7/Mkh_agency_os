package com.mkh.agencyos.flow;

import static org.junit.jupiter.api.Assertions.*;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.billing.internal.InvoiceService;
import com.mkh.agencyos.billing.internal.WiredBilling;
import com.mkh.agencyos.billing.internal.WiredPortalBilling;
import com.mkh.agencyos.clients.ClientsApi;
import com.mkh.agencyos.clients.internal.WiredClients;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.documents.DocumentRenderer;
import com.mkh.agencyos.files.FileCategory;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.files.internal.WiredFiles;
import com.mkh.agencyos.growthpartners.internal.WiredPortalAccount;
import com.mkh.agencyos.notifications.InAppNotifications;
import com.mkh.agencyos.projects.internal.WiredPortalProjects;
import com.mkh.agencyos.search.internal.WiredSearch;
import com.mkh.agencyos.settings.SettingsApi;
import com.mkh.agencyos.settings.internal.WiredSettings;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.DriverManager;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Growth Partner client portal isolation (C-33) against the real schema (V1–V12) and the production portal classes.
 * Two clients, each with its own Growth Partner account, project, files, messages, invoices and payments. Every
 * portal read and download is tried across the boundary and must answer 404; inside the boundary only client-facing
 * material is returned (A-26..A-30). Controllers are called directly here (no HTTP), so this tests
 * the code-level filter that applies even if an annotation were wrong.
 */
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "IT_FLOW_DB_URL", matches = "jdbc:postgresql:.+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PortalIsolationFlowIT {

    JdbcClient jdbc;
    FileStore files;
    WiredPortalProjects projects;
    WiredPortalBilling billing;
    WiredPortalAccount account;
    WiredSearch search;
    final List<String> notified = new ArrayList<>();

    UUID founder, pm, gpA, gpB, gpSuspended, clientA, clientB, projectA, projectB;
    UUID approvedFile, submittedFile, sharedFile, unsharedFile, clientDocA, clientDocAUnshared, clientDocB;
    UUID invoiceA, invoiceADraft, invoiceB, paymentA, paymentVoided, paymentB;

    @org.junit.jupiter.api.AfterAll
    void signOut() {
        SecurityContextHolder.clearContext(); // never leak a test identity into the next test class on this thread
    }

    @BeforeAll
    void wire() throws Exception {
        jdbc = FlowDatabase.fresh();
        AuditTrail audit = new AuditTrail() {
            public void record(String action, String type, Object id, Map<String, ?> b, Map<String, ?> a) { }
            public void activity(String type, UUID id, String t, Map<String, ?> p) { }
        };
        InAppNotifications inApp = (u, t, ti, b, l, et, eid) -> notified.add(u + ":" + t);
        AppProperties props = new AppProperties(AppProperties.Env.TEST, "https://os.mkh.test", List.of(), null, null,
                new AppProperties.Files("local", Files.createTempDirectory("mkh-portal").toString(), 10_000_000, 100_000_000, 10_000_000), null);
        files = WiredFiles.create(jdbc, props);
        SettingsApi settings = WiredSettings.create(jdbc);
        ClientsApi clients = WiredClients.create(jdbc, settings, audit);
        InvoiceService invoices = WiredBilling.service(jdbc, settings, clients, audit, new BusinessClock(Clock.systemUTC()), new DocumentRenderer(), files,
                m -> { }, e -> { });
        account = new WiredPortalAccount(jdbc, files);
        projects = new WiredPortalProjects(jdbc, account.scope, files, inApp, audit);
        billing = new WiredPortalBilling(jdbc, account.scope, invoices, new DocumentRenderer(), files);
        search = new WiredSearch(jdbc);

        // one Founder per database (uq_single_founder): reuse it when the quote-to-cash test ran first
        founder = jdbc.sql("SELECT id FROM app_user WHERE role = 'FOUNDER'").query(UUID.class).optional()
                .orElseGet(() -> user("founder@portal.test", "Founder", "FOUNDER", null, "ACTIVE"));
        pm = user("pm@portal.test", "Project Lead", "EMPLOYEE", "STANDARD", "ACTIVE");
        clientA = client("CL-PA", "Alpha Foods");
        clientB = client("CL-PB", "Beta Motors");
        gpA = partner("gp-a@portal.test", "Alpha Contact", "GP-A", clientA, "ACTIVE");
        gpB = partner("gp-b@portal.test", "Beta Contact", "GP-B", clientB, "ACTIVE");
        gpSuspended = partner("gp-old@portal.test", "Former Alpha Contact", "GP-OLD", clientA, "SUSPENDED");
        projectA = project("PRJ-PA", clientA, "Alpha Project Website");
        projectB = project("PRJ-PB", clientB, "Beta Project App");
        jdbc.sql("INSERT INTO project_member (project_id, user_id, project_role, added_by) VALUES (:p, :u, 'MANAGER', :f)")
                .param("p", projectA).param("u", pm).param("f", founder).update();

        jdbc.sql("INSERT INTO milestone (id, project_id, title, status) VALUES (:id, :p, 'Launch', 'OPEN')").param("id", UUID.randomUUID()).param("p", projectA).update();
        task(projectA, "Visible task", true);
        task(projectA, "Internal task", false);
        task(projectB, "Beta visible task", true);

        approvedFile = file("homepage.pdf", FileCategory.DELIVERABLE, "project", projectA);
        submittedFile = file("draft-copy.pdf", FileCategory.DELIVERABLE, "project", projectA);
        deliverable(projectA, approvedFile, "Homepage design", "APPROVED");
        deliverable(projectA, submittedFile, "Draft copy", "SUBMITTED");
        sharedFile = file("brief.pdf", FileCategory.PROJECT_FILE, "project", projectA);
        unsharedFile = file("internal-costing.pdf", FileCategory.PROJECT_FILE, "project", projectA);
        files.setClientVisible(sharedFile, true);
        comment(projectA, pm, "Internal: margin is thin", "INTERNAL");
        comment(projectA, pm, "Hello from the team", "CLIENT");
        comment(projectB, pm, "Hello Beta", "CLIENT");

        clientDocA = file("contract-A.pdf", FileCategory.CLIENT_DOCUMENT, "client", clientA);
        clientDocAUnshared = file("notes-A.pdf", FileCategory.CLIENT_DOCUMENT, "client", clientA);
        clientDocB = file("contract-B.pdf", FileCategory.CLIENT_DOCUMENT, "client", clientB);
        files.setClientVisible(clientDocA, true);
        files.setClientVisible(clientDocB, true);

        invoiceA = invoice(clientA, "INV-PA-1", "ISSUED", "1000", "400");
        invoiceADraft = invoice(clientA, null, "DRAFT", "500", "0");
        invoiceB = invoice(clientB, "INV-PB-1", "ISSUED", "800", "0");
        UUID proof = file("proof-A.pdf", FileCategory.PAYMENT_PROOF, "invoice", invoiceA);
        paymentA = payment(invoiceA, "400", "A-PAY", proof, false);
        paymentVoided = payment(invoiceA, "100", "A-VOID", file("proof-void.pdf", FileCategory.PAYMENT_PROOF, "invoice", invoiceA), true);
        paymentB = payment(invoiceB, "50", "B-PAY", file("proof-B.pdf", FileCategory.PAYMENT_PROOF, "invoice", invoiceB), true);
    }

    @Test @Order(1)
    void eachPartnerSeesOnlyItsOwnClientsProjects() {
        as(gpA);
        assertEquals(List.of(projectA), projects.list());
        assertThrows(ApiException.class, () -> projects.view(projectB));
        as(gpB);
        assertEquals(List.of(projectB), projects.list());
        assertThrows(ApiException.class, () -> projects.view(projectA));
    }

    @Test @Order(2)
    void projectViewShowsOnlyClientFacingMaterial() {
        as(gpA);
        var v = projects.view(projectA);
        assertEquals(List.of("Visible task"), v.get("tasks"));
        assertEquals(List.of("Homepage design"), v.get("deliverables"));
        assertEquals(List.of("brief.pdf"), v.get("documents"));
        assertEquals(List.of("Hello from the team"), v.get("messages"));
        assertEquals(List.of("Launch"), v.get("milestones"));
    }

    @Test @Order(3)
    void downloadsAreLimitedToApprovedDeliverablesAndSharedFiles() throws Exception {
        as(gpA);
        assertEquals("homepage.pdf", new String(projects.download(projectA, approvedFile), StandardCharsets.UTF_8));
        assertEquals("brief.pdf", new String(projects.download(projectA, sharedFile), StandardCharsets.UTF_8));
        assertThrows(ApiException.class, () -> projects.download(projectA, submittedFile));
        assertThrows(ApiException.class, () -> projects.download(projectA, unsharedFile));
        as(gpB);
        assertThrows(ApiException.class, () -> projects.download(projectA, approvedFile));
        assertThrows(ApiException.class, () -> projects.download(projectB, approvedFile), "a file id from another project is refused");
    }

    @Test @Order(4)
    void clientMessagesReachTheTeamAndStayInsideTheProject() {
        as(gpA);
        notified.clear();
        projects.message(projectA, "Can we move the launch?");
        assertTrue(notified.contains(pm + ":CLIENT_MESSAGE"), "project team is notified");
        assertEquals("CLIENT", jdbc.sql("SELECT visibility FROM project_comment WHERE body = 'Can we move the launch?'").query(String.class).single());
        assertTrue(projects.view(projectA).get("messages").contains("Can we move the launch?"));
        as(gpB);
        assertThrows(ApiException.class, () -> projects.message(projectA, "intrusion"));
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM project_comment WHERE body = 'intrusion'").query(Long.class).single());
    }

    @Test @Order(5)
    void billingShowsOwnIssuedInvoicesAndNonVoidedPaymentsOnly() throws Exception {
        as(gpA);
        assertEquals(List.of("INV-PA-1"), billing.invoiceNumbers(), "no drafts, no other client's invoices");
        assertEquals(List.of("A-PAY"), billing.paymentReferences(invoiceA), "voided payments are left out");
        assertEquals(List.of(paymentA), billing.paymentIds());
        assertEquals("proof-A.pdf", new String(billing.proof(paymentA), StandardCharsets.UTF_8));
        assertThrows(ApiException.class, () -> billing.proof(paymentVoided));
        assertThrows(ApiException.class, () -> billing.proof(paymentB));
        assertThrows(ApiException.class, () -> billing.paymentReferences(invoiceB));
        assertThrows(ApiException.class, () -> billing.paymentReferences(invoiceADraft));
        assertEquals("invoice-pdf", new String(billing.pdf(invoiceA), StandardCharsets.UTF_8));
        assertThrows(ApiException.class, () -> billing.pdf(invoiceB));
        assertThrows(ApiException.class, () -> billing.pdf(invoiceADraft));
        as(gpB);
        assertEquals(List.of("INV-PB-1"), billing.invoiceNumbers());
        assertTrue(billing.paymentIds().isEmpty(), "Beta's only payment is voided");
    }

    @Test @Order(6)
    void accountAndDocumentsAreScopedToTheClient() throws Exception {
        as(gpA);
        assertEquals("Alpha Foods", account.clientName());
        assertEquals(1, account.activeProjects());
        assertEquals(1, account.openInvoices());
        assertEquals(List.of("contract-A.pdf"), account.documents());
        assertEquals("contract-A.pdf", new String(account.document(clientDocA), StandardCharsets.UTF_8));
        assertThrows(ApiException.class, () -> account.document(clientDocAUnshared));
        assertThrows(ApiException.class, () -> account.document(clientDocB));
        assertFalse(account.recentMessages().contains("Internal: margin is thin"));
    }

    @Test @Order(7)
    void suspendedPartnersAndStaffHaveNoPortalScope() {
        as(gpSuspended);
        assertThrows(ApiException.class, () -> projects.list());
        assertThrows(ApiException.class, () -> billing.invoiceNumbers());
        as(pm);
        assertThrows(ApiException.class, () -> account.clientName());
    }

    @Test @Order(8)
    void searchForAPartnerReturnsOnlyItsPortalRecords() {
        as(gpA);
        assertEquals(List.of("Alpha Project Website"), search.titles("Project"));
        assertEquals(List.of("Invoice INV-PA-1"), search.titles("INV-P"));
        assertTrue(search.titles("Beta").isEmpty());
    }

    // ---- helpers -------------------------------------------------------------------------------

    private void as(UUID user) {
        String profile = user.equals(pm) ? "EMPLOYEE_STANDARD" : "GROWTH_PARTNER";
        List<SimpleGrantedAuthority> perms = profile.equals("GROWTH_PARTNER")
                ? List.of(new SimpleGrantedAuthority("PORTAL_PROJECT_VIEW"), new SimpleGrantedAuthority("PORTAL_BILLING_VIEW"), new SimpleGrantedAuthority("PORTAL_MESSAGE"))
                : List.of(new SimpleGrantedAuthority("WORK_VIEW_OWN"));
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(FlowDatabase.jwt(user, profile), perms, user.toString()));
    }

    private UUID user(String email, String name, String role, String level, String status) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO app_user (id, email, password_hash, full_name, role, access_level, status, email_verified_at)
                VALUES (:id, :e, '{bcrypt}x', :n, :r, :l, :s, now())""").param("id", id).param("e", email).param("n", name).param("r", role)
                .param("l", level).param("s", status).update();
        return id;
    }

    private UUID partner(String email, String name, String code, UUID client, String status) {
        UUID id = user(email, name, "GROWTH_PARTNER", null, status);
        jdbc.sql("INSERT INTO growth_partner_profile (user_id, partner_code, client_id) VALUES (:u, :c, :cl)").param("u", id).param("c", code)
                .param("cl", client).update();
        return id;
    }

    private UUID client(String code, String name) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO client (id, client_code, name, default_currency, created_by) VALUES (:id, :c, :n, 'PKR', :f)").param("id", id)
                .param("c", code).param("n", name).param("f", founder).update();
        return id;
    }

    private UUID project(String code, UUID client, String name) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO project (id, project_code, client_id, name, status, created_by) VALUES (:id, :c, :cl, :n, 'ACTIVE', :f)").param("id", id)
                .param("c", code).param("cl", client).param("n", name).param("f", founder).update();
        return id;
    }

    private void task(UUID project, String title, boolean visible) {
        jdbc.sql("INSERT INTO task (id, project_id, title, created_by, client_visible) VALUES (:id, :p, :t, :f, :v)").param("id", UUID.randomUUID())
                .param("p", project).param("t", title).param("f", founder).param("v", visible).update();
    }

    private UUID file(String name, FileCategory category, String ownerType, UUID owner) {
        return files.storeGenerated(name, "application/pdf", name.getBytes(StandardCharsets.UTF_8), category, ownerType, owner).id();
    }

    private void deliverable(UUID project, UUID file, String title, String status) {
        jdbc.sql("""
                INSERT INTO project_deliverable (id, project_id, file_id, title, version_no, status, submitted_by, reviewed_by, reviewed_at)
                VALUES (:id, :p, :f, :t, 1, :s, :pm, CASE WHEN :s = 'APPROVED' THEN CAST(:fo AS uuid) END, CASE WHEN :s = 'APPROVED' THEN now() END)""")
                .param("id", UUID.randomUUID()).param("p", project).param("f", file).param("t", title).param("s", status).param("pm", pm)
                .param("fo", founder).update();
    }

    private void comment(UUID project, UUID author, String body, String visibility) {
        jdbc.sql("INSERT INTO project_comment (id, project_id, author_id, body, visibility) VALUES (:id, :p, :a, :b, :v)").param("id", UUID.randomUUID())
                .param("p", project).param("a", author).param("b", body).param("v", visibility).update();
    }

    private UUID invoice(UUID client, String number, String status, String total, String paid) {
        UUID id = UUID.randomUUID();
        boolean issued = !status.equals("DRAFT");
        UUID pdf = issued ? files.storeGenerated("Invoice-" + number + ".pdf", "application/pdf", "invoice-pdf".getBytes(StandardCharsets.UTF_8),
                FileCategory.GENERATED_PDF, "invoice", id).id() : null;
        jdbc.sql("""
                INSERT INTO invoice (id, number, client_id, invoice_type, currency, issue_date, due_date, status, subtotal, total, amount_paid, balance_due,
                  issued_at, pdf_file_id, created_by)
                VALUES (:id, :n, :c, 'MANUAL', 'PKR', CASE WHEN :i THEN DATE '2026-11-01' END, CASE WHEN :i THEN DATE '2026-11-30' END, :s,
                  CAST(:t AS numeric), CAST(:t AS numeric), CAST(:p AS numeric), CAST(:t AS numeric) - CAST(:p AS numeric), CASE WHEN :i THEN now() END, :pdf, :f)""")
                .param("id", id).param("n", number).param("c", client).param("i", issued).param("s", status).param("t", total).param("p", paid)
                .param("pdf", pdf).param("f", founder).update();
        return id;
    }

    private UUID payment(UUID invoice, String amount, String reference, UUID proof, boolean voided) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO payment (id, invoice_id, amount, currency, exchange_rate_to_pkr, amount_pkr, payment_date, method, reference, proof_file_id,
                  recorded_by, voided_at, voided_by, void_reason)
                VALUES (:id, :i, CAST(:a AS numeric), 'PKR', 1, CAST(:a AS numeric), DATE '2026-11-05', 'BANK_TRANSFER', :r, :proof, :f,
                  CASE WHEN :v THEN now() END, CASE WHEN :v THEN CAST(:f AS uuid) END, CASE WHEN :v THEN 'entered twice' END)""")
                .param("id", id).param("i", invoice).param("a", amount).param("r", reference).param("proof", proof).param("f", founder).param("v", voided)
                .update();
        return id;
    }
}
