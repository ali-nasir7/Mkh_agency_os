package com.mkh.agencyos.flow;

import static org.junit.jupiter.api.Assertions.*;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.billing.internal.InvoiceService;
import com.mkh.agencyos.billing.internal.WiredBilling;
import com.mkh.agencyos.clients.ClientsApi;
import com.mkh.agencyos.clients.internal.WiredClients;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.documents.DocumentRenderer;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.files.internal.WiredFiles;
import com.mkh.agencyos.finance.FinanceReports;
import com.mkh.agencyos.finance.internal.WiredFinance;
import com.mkh.agencyos.leads.LeadsApi;
import com.mkh.agencyos.leads.internal.WiredLeads;
import com.mkh.agencyos.notifications.EmailMessage;
import com.mkh.agencyos.notifications.EmailOutbox;
import com.mkh.agencyos.notifications.InAppNotifications;
import com.mkh.agencyos.projects.ProjectsApi;
import com.mkh.agencyos.projects.internal.WiredProjects;
import com.mkh.agencyos.quotations.internal.WiredQuotations;
import com.mkh.agencyos.quotations.internal.WiredQuotations.Line;
import com.mkh.agencyos.retainers.internal.WiredRetainers;
import com.mkh.agencyos.retainers.internal.RetainerService;
import com.mkh.agencyos.settings.SettingsApi;
import com.mkh.agencyos.settings.internal.WiredSettings;
import com.mkh.agencyos.users.AccessLevel;
import com.mkh.agencyos.users.Role;
import com.mkh.agencyos.users.UserDirectory;
import com.mkh.agencyos.users.UserStatus;
import com.mkh.agencyos.users.UserSummary;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
 * Quote-to-cash against a real PostgreSQL schema (V1–V11), running the production service classes:
 * lead → quotation (one-time + monthly lines, document discount) → send (number, PDF, email with
 * attachment, lead PROPOSAL_SENT) → accept (client, draft invoice, retainer, project) → issue → partial
 * and final payments at different rates → void → credit note → retainer draft → overdue → reports.
 * Expected figures are worked out by hand in the comments.
 */
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "IT_FLOW_DB_URL", matches = "jdbc:postgresql:.+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class QuoteToCashFlowIT {

    static final BigDecimal D(String s) { return new BigDecimal(s); }

    final List<EmailMessage> emails = new ArrayList<>();
    final List<String> auditActions = new ArrayList<>();
    final List<Object> events = new ArrayList<>();
    final MutableClock clock = new MutableClock(Instant.parse("2026-11-07T07:00:00Z"));

    JdbcClient jdbc;
    UUID founderId, pmId, leadId;
    WiredQuotations quotations;
    WiredBilling billing;
    WiredRetainers retainers;
    FinanceReports reports;
    LeadsApi leads;
    ClientsApi clients;
    FileStore files;
    DocumentRenderer renderer;

    // carried between steps
    UUID quotationId, clientId, invoiceId, retainerId, projectId, payment2, retainerInvoiceId;

    @org.junit.jupiter.api.AfterAll
    void signOut() {
        SecurityContextHolder.clearContext(); // never leak a test identity into the next test class on this thread
    }

    @BeforeAll
    void wire() throws Exception {
        jdbc = FlowDatabase.fresh();
        founderId = UUID.randomUUID();
        pmId = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_user (id, email, password_hash, full_name, role, status, email_verified_at) VALUES (:id, 'founder@mkh.test', '{bcrypt}x', 'Founder', 'FOUNDER', 'ACTIVE', now())")
                .param("id", founderId).update();
        jdbc.sql("INSERT INTO app_user (id, email, password_hash, full_name, role, access_level, status, email_verified_at) VALUES (:id, 'pm@mkh.test', '{bcrypt}x', 'Project Lead', 'EMPLOYEE', 'STANDARD', 'ACTIVE', now())")
                .param("id", pmId).update();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(FlowDatabase.jwt(founderId, "FOUNDER"),
                List.of(new SimpleGrantedAuthority("INVOICE_MANAGE")), founderId.toString()));

        AuditTrail audit = new AuditTrail() {
            public void record(String action, String type, Object id, Map<String, ?> b, Map<String, ?> a) { auditActions.add(action); }
            public void activity(String type, UUID id, String t, Map<String, ?> p) { }
        };
        EmailOutbox outbox = emails::add;
        InAppNotifications inApp = (u, t, ti, b, l, et, eid) -> { };
        UserSummary founder = new UserSummary(founderId, "founder@mkh.test", "Founder", Role.FOUNDER, null, UserStatus.ACTIVE);
        UserDirectory users = new UserDirectory() {
            public Optional<UserSummary> find(UUID id) { return Optional.empty(); }
            public Map<UUID, UserSummary> findAll(Collection<UUID> ids) { return Map.of(); }
            public UserSummary requireActiveEmployee(UUID id) { return new UserSummary(id, "pm@mkh.test", "Project Lead", Role.EMPLOYEE, AccessLevel.STANDARD, UserStatus.ACTIVE); }
            public Set<String> permissionsOf(UUID userId) { return Set.of(); }
            public Optional<UserSummary> founder() { return Optional.of(founder); }
        };
        BusinessClock bc = new BusinessClock(clock);
        SettingsApi settings = WiredSettings.create(jdbc);
        clients = WiredClients.create(jdbc, settings, audit);
        leads = WiredLeads.create(jdbc, clients, audit);
        ProjectsApi projects = WiredProjects.create(jdbc, settings, audit);
        AppProperties props = new AppProperties(AppProperties.Env.TEST, "https://os.mkh.test", List.of(), null, null,
                new AppProperties.Files("local", Files.createTempDirectory("mkh-files").toString(), 10_000_000, 100_000_000, 10_000_000), null);
        files = WiredFiles.create(jdbc, props);
        renderer = new DocumentRenderer();
        InvoiceService invoiceService = WiredBilling.service(jdbc, settings, clients, audit, bc, renderer, files, outbox, events::add);
        billing = new WiredBilling(invoiceService);
        RetainerService retainerService = WiredRetainers.service(jdbc, settings, clients, invoiceService, audit, bc, outbox, inApp, users);
        retainers = new WiredRetainers(retainerService);
        quotations = new WiredQuotations(jdbc, settings, clients, leads, invoiceService, retainerService, projects, renderer, files, outbox, audit, bc);
        reports = WiredFinance.create(jdbc);

        leadId = UUID.randomUUID();
        jdbc.sql("INSERT INTO lead (id, name, company, email, status, created_by) VALUES (:id, 'Sara Khan', 'Northwind Clinics', 'sara@northwind.test', 'QUALIFIED', :me)")
                .param("id", leadId).param("me", founderId).update();
    }

    @Test @Order(1)
    void quotationTotalsAreCalculatedOnTheServer() {
        quotationId = quotations.create(leadId, null, "USD", "PERCENT", "10", List.of(
                new Line("Custom Shopify store", "ONE_TIME", "1", "2000", null, null),
                new Line("Logo refresh", "ONE_TIME", "2", "150", "50", null),
                new Line("Monthly SEO retainer", "MONTHLY", "1", "400", null, "5")));
        var h = quotations.header(quotationId);
        // one-time: 2000 + (300 − 50) = 2250; 10 % document discount = 225 → 2025; no tax (company default 0 %, C-07)
        assertEquals(D("2300.00"), h.subtotalOneTime());
        assertEquals(D("275.00"), h.discountTotal());
        assertEquals(D("2025.00"), h.totalOneTime());
        // monthly: 400 + 5 % = 420, document discount does not apply to monthly lines
        assertEquals(D("20.00"), h.taxMonthly());
        assertEquals(D("420.00"), h.totalMonthly());
        assertEquals("DRAFT", h.status());
        assertNull(h.number());
    }

    @Test @Order(2)
    void sendingNumbersTheQuotationStoresThePdfAndEmailsIt() {
        quotations.send(quotationId, true);
        var h = quotations.header(quotationId);
        assertEquals("SENT", h.status());
        assertNotNull(h.number());
        assertEquals(LocalDate.of(2026, 11, 7), h.issueDate());
        assertNotNull(h.pdfFileId());
        EmailMessage mail = last("quotation-sent");
        assertEquals("sara@northwind.test", mail.to());
        assertEquals(h.pdfFileId(), mail.attachmentFileId());
        assertEquals("PROPOSAL_SENT", leads.find(leadId).orElseThrow().status());
        assertThrows(ApiException.class, () -> quotations.send(quotationId, false), "a sent quotation cannot be sent again");
    }

    @Test @Order(3)
    void acceptingConvertsWithoutReEntry() {
        var c = quotations.accept(quotationId, true, pmId, null);
        clientId = c.clientId();
        invoiceId = c.invoiceId();
        assertEquals(1, c.retainerIds().size());
        retainerId = c.retainerIds().get(0);
        projectId = c.projectId();
        assertNotNull(projectId);
        assertEquals("CONVERTED", quotations.header(quotationId).status());
        var lead = leads.find(leadId).orElseThrow();
        assertEquals("WON", lead.status());
        assertEquals("Northwind Clinics", clients.find(clientId).orElseThrow().company());
        // draft invoice reproduces the quotation's one-time total exactly (document discount applied once)
        assertEquals("DRAFT", billing.status(invoiceId));
        assertEquals(D("2025.00"), billing.total(invoiceId));
        assertEquals(2, billing.lineCount(invoiceId));
        assertEquals(D("50.00"), billing.lineDiscount(invoiceId, 1), "entered line discount is kept as entered");
        // retainer: 400/month before tax, tax 5 % applied on each invoice
        assertEquals(D("400.00"), retainers.amount(retainerId));
        assertEquals(LocalDate.of(2026, 11, 7), retainers.next(retainerId));
        assertThrows(ApiException.class, () -> quotations.accept(quotationId, false, null, null), "conversion cannot repeat");
        Long projectsFromQuote = jdbc.sql("SELECT count(*) FROM project WHERE source_quotation_id = :q").param("q", quotationId).query(Long.class).single();
        assertEquals(1L, projectsFromQuote);
    }

    @Test @Order(4)
    void issuingNeedsARateForForeignCurrencyAndFreezesTheInvoice() {
        assertThrows(ApiException.class, () -> billing.issue(invoiceId, null, null, null, false), "USD needs the PKR rate (C-06)");
        billing.issue(invoiceId, null, null, D("280"), true);
        assertEquals("ISSUED", billing.status(invoiceId));
        assertNotNull(billing.number(invoiceId));
        assertNotNull(billing.pdf(invoiceId));
        assertEquals(billing.pdf(invoiceId), last("invoice-issued").attachmentFileId());
        assertThrows(RuntimeException.class, () -> jdbc.sql("UPDATE invoice_item SET unit_price = 1 WHERE invoice_id = :i").param("i", invoiceId).update(),
                "issued lines are frozen by the database");
        BigDecimal due = jdbc.sql("SELECT due_date - issue_date FROM invoice WHERE id = :i").param("i", invoiceId).query(BigDecimal.class).single();
        assertTrue(due.signum() >= 0);
    }

    @Test @Order(5)
    void paymentsRecordTheirOwnRateAndDriveTheStatus() {
        billing.pay(invoiceId, D("1000"), null, D("278"));
        assertEquals("PARTIALLY_PAID", billing.status(invoiceId));
        assertEquals(D("1025.00"), billing.balance(invoiceId));
        assertThrows(ApiException.class, () -> billing.pay(invoiceId, D("2000"), null, D("280")), "overpayment is rejected");
        assertThrows(ApiException.class, () -> billing.pay(invoiceId, D("10"), LocalDate.of(2026, 12, 1), D("280")), "future payment date is rejected");
        payment2 = billing.pay(invoiceId, D("1025"), null, D("281"));
        assertEquals("PAID", billing.status(invoiceId));
        assertEquals(D("0.00"), billing.balance(invoiceId));
        billing.voidPayment(payment2, "Bank reversed the transfer");
        assertEquals("PARTIALLY_PAID", billing.status(invoiceId));
        assertEquals(D("1025.00"), billing.balance(invoiceId));
        billing.pay(invoiceId, D("1025"), null, D("281"));
        assertEquals("PAID", billing.status(invoiceId));
        assertEquals(3, events.stream().filter(e -> e.getClass().getSimpleName().equals("PaymentRecorded")).count());
        assertTrue(auditActions.contains("PAYMENT_VOIDED"));
    }

    @Test @Order(6)
    void retainerDraftIsCreatedOncePerPeriod() {
        retainerInvoiceId = retainers.generate(retainerId);
        assertNotNull(retainerInvoiceId, "billing date today is inside the lead window");
        assertEquals("DRAFT", billing.status(retainerInvoiceId));
        assertEquals(D("420.00"), billing.total(retainerInvoiceId)); // 400 + 5 %
        assertEquals(LocalDate.of(2026, 12, 7), retainers.next(retainerId));
        assertNull(retainers.generate(retainerId), "next period is not due yet");
        Long count = jdbc.sql("SELECT count(*) FROM invoice WHERE retainer_id = :r").param("r", retainerId).query(Long.class).single();
        assertEquals(1L, count);
        String period = jdbc.sql("SELECT period_start || '/' || period_end FROM invoice WHERE id = :i").param("i", retainerInvoiceId).query(String.class).single();
        assertEquals("2026-11-07/2026-12-06", period);
    }

    @Test @Order(7)
    void creditNoteReducesTheBalanceAndCannotExceedIt() {
        billing.issue(retainerInvoiceId, null, null, D("280"), false);
        assertThrows(ApiException.class, () -> billing.creditNote(retainerInvoiceId, D("500"), "Too much"));
        billing.creditNote(retainerInvoiceId, D("20"), "Two days of service paused");
        assertEquals(D("400.00"), billing.balance(retainerInvoiceId));
        assertEquals("ISSUED", billing.status(retainerInvoiceId));
        assertThrows(ApiException.class, () -> billing.cancel(retainerInvoiceId, "x"), "credited invoices cannot be cancelled");
    }

    @Test @Order(8)
    void reportsKeepInvoicedCollectedOutstandingAndExpensesSeparate() {
        UUID category = jdbc.sql("SELECT id FROM expense_category ORDER BY name LIMIT 1").query(UUID.class).optional().orElseGet(() -> {
            UUID id = UUID.randomUUID();
            jdbc.sql("INSERT INTO expense_category (id, name) VALUES (:id, 'Software')").param("id", id).update();
            return id;
        });
        jdbc.sql("""
                INSERT INTO expense (id, category_id, expense_date, amount, currency, exchange_rate_to_pkr, amount_pkr, payment_method, description, status, created_by, approved_by, approved_at)
                VALUES (:id, :c, DATE '2026-11-05', 10000, 'PKR', 1, 10000, 'CARD', 'Hosting', 'APPROVED', :me, :me, now())""")
                .param("id", UUID.randomUUID()).param("c", category).param("me", founderId).update();
        var s = reports.summary(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
        // invoiced: 2025 × 280 = 567,000 + 420 × 280 = 117,600 → 684,600; credit note 20 × 280 = 5,600
        assertEquals(D("684600.00"), s.invoicedPkr().setScale(2));
        assertEquals(D("5600.00"), s.creditNotesPkr().setScale(2));
        // collected (voided payment excluded): 1000 × 278 + 1025 × 281 = 278,000 + 288,025 = 566,025
        assertEquals(D("566025.00"), s.collectedPkr().setScale(2));
        assertEquals(D("10000.00"), s.expensesPkr().setScale(2));
        assertEquals(D("556025.00"), s.netCashPkr().setScale(2));
        // outstanding: 400 USD × 280 = 112,000
        assertEquals(D("112000.00"), s.outstandingPkr().setScale(2));
        // exchange difference on the fully paid invoice: 566,025 − 2025 × 280 = −975
        assertEquals(D("-975.00"), s.exchangeDifferencePkr().setScale(2));
        var monthly = reports.monthly(LocalDate.of(2026, 11, 30), 3);
        assertEquals(List.of("2026-09", "2026-10", "2026-11"), monthly.stream().map(FinanceReports.Month::month).toList());
        assertEquals(D("679000.00"), monthly.get(2).invoicedPkr().setScale(2)); // net of the credit note
        var byService = reports.byService(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
        assertEquals(D("684600.00"), byService.stream().map(FinanceReports.Breakdown::invoicedPkr).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2),
                "line shares add back up to the invoice totals");
        var byClient = reports.byClient(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), 10);
        assertEquals(1, byClient.size());
        assertEquals(D("112000.00"), byClient.get(0).outstandingPkr().setScale(2));
    }

    @Test @Order(9)
    void overdueJobMarksAndEmailsOnce() {
        clock.advance(Duration.ofDays(60));
        int before = (int) emails.stream().filter(m -> m.templateKey().equals("invoice-overdue")).count();
        assertEquals(1, billing.markOverdue());
        assertEquals("OVERDUE", billing.status(retainerInvoiceId));
        assertEquals(0, billing.markOverdue(), "already overdue");
        long overdueMails = emails.stream().filter(m -> m.templateKey().equals("invoice-overdue")).count();
        assertEquals(before + 1, overdueMails);
        // a partial payment keeps it overdue; settling it makes it PAID
        billing.pay(retainerInvoiceId, D("100"), null, D("282"));
        assertEquals("OVERDUE", billing.status(retainerInvoiceId));
        billing.pay(retainerInvoiceId, D("300"), null, D("282"));
        assertEquals("PAID", billing.status(retainerInvoiceId));
    }

    @Test @Order(10)
    void quotationPdfRendersAndExpiryOnlyTouchesSentQuotations() {
        byte[] pdf = quotations.pdfPreview(quotationId, renderer);
        assertEquals("%PDF", new String(pdf, 0, 4));
        assertEquals(0, quotations.expire(), "converted quotations never expire");
    }

    private EmailMessage last(String template) {
        for (int i = emails.size() - 1; i >= 0; i--) if (emails.get(i).templateKey().equals(template)) return emails.get(i);
        fail("no email " + template);
        return null;
    }

    static final class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant start) { this.now = start; }
        void advance(Duration d) { now = now.plus(d); }
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Karachi"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
