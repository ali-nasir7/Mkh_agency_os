package com.mkh.agencyos.billing.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.documents.DocumentKind;
import com.mkh.agencyos.documents.DocumentRenderer;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Client portal billing (C-33): the Growth Partner's own invoices, payment history, payment proofs and credit notes.
 * Every query is filtered by the caller's client id from {@link PortalScope}. Drafts are never shown; voided payments
 * are left out of the history (A-30, docs/00 §6). Internal fields (exchange rates to PKR, who recorded a payment,
 * internal notes, status-change actors) are not returned.
 */
@RestController
@RequestMapping("/api/v1/portal")
@PreAuthorize(Perm.HAS + Perm.PORTAL_BILLING_VIEW + Perm.END)
class PortalBillingController {

    record InvoiceCard(UUID id, String number, String currency, String status, LocalDate issueDate, LocalDate dueDate, BigDecimal total,
                       BigDecimal amountPaid, BigDecimal amountCredited, BigDecimal balanceDue, String projectName) { }
    record Line(int lineNo, String description, BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountAmount, BigDecimal taxRate,
                BigDecimal lineTotal) { }
    record Payment(UUID id, UUID invoiceId, String invoiceNumber, LocalDate paymentDate, BigDecimal amount, String currency, String method,
                   String reference, boolean hasProof) { }
    record CreditNote(UUID id, String number, BigDecimal amount, String currency, String reason, Instant issuedAt, boolean hasPdf) { }
    record InvoiceView(InvoiceCard invoice, LocalDate periodStart, LocalDate periodEnd, BigDecimal subtotal, BigDecimal discountTotal,
                       BigDecimal taxTotal, String paymentInstructions, List<Line> lines, List<Payment> payments, List<CreditNote> creditNotes) { }

    static final String CARD = """
            SELECT i.*, p.name AS project_name FROM invoice i LEFT JOIN project p ON p.id = i.project_id
            """;

    private final JdbcClient jdbc;
    private final PortalScope scope;
    private final InvoiceService invoices;
    private final DocumentRenderer renderer;
    private final FileStore files;

    PortalBillingController(JdbcClient jdbc, PortalScope scope, InvoiceService invoices, DocumentRenderer renderer, FileStore files) {
        this.jdbc = jdbc; this.scope = scope; this.invoices = invoices; this.renderer = renderer; this.files = files;
    }

    @GetMapping("/invoices")
    List<InvoiceCard> invoices() {
        UUID client = scope.requireClientId();
        return jdbc.sql(CARD + "WHERE i.client_id = :c AND i.status <> 'DRAFT' ORDER BY i.issue_date DESC, i.number DESC")
                .param("c", client).query((rs, n) -> card(rs)).list();
    }

    @GetMapping("/invoices/{id}")
    InvoiceView invoice(@PathVariable UUID id) {
        UUID client = scope.requireClientId();
        return jdbc.sql(CARD + "WHERE i.id = :id AND i.client_id = :c AND i.status <> 'DRAFT'").param("id", id).param("c", client)
                .query((rs, n) -> new InvoiceView(card(rs), Db.date(rs, "period_start"), Db.date(rs, "period_end"), rs.getBigDecimal("subtotal"),
                        rs.getBigDecimal("discount_total"), rs.getBigDecimal("tax_total"), rs.getString("payment_instructions"), lines(id),
                        payments(client, id), creditNotes(id))).optional().orElseThrow(() -> ApiException.notFound("Invoice"));
    }

    /** All non-voided payments on the client's invoices, newest first. */
    @GetMapping("/payments")
    List<Payment> payments() {
        return payments(scope.requireClientId(), null);
    }

    @GetMapping("/invoices/{id}/pdf")
    @Transactional(readOnly = true)
    ResponseEntity<?> pdf(@PathVariable UUID id) {
        requireOwnInvoice(id);
        var h = invoices.header(id);
        if (h.pdfFileId() != null) {
            StoredFile f = files.find(h.pdfFileId()).orElseThrow(() -> ApiException.notFound("PDF"));
            return FileResponses.attachment(f, files.open(f.id()));
        }
        // Invoices issued before PDFs were archived: render from the stored, immutable lines.
        return FileResponses.bytes("Invoice-" + h.number() + ".pdf", "application/pdf", renderer.invoice(invoices.sheet(id, DocumentKind.INVOICE)));
    }

    @GetMapping("/payments/{paymentId}/proof")
    ResponseEntity<InputStreamResource> proof(@PathVariable UUID paymentId) {
        UUID client = scope.requireClientId();
        UUID fileId = jdbc.sql("""
                SELECT p.proof_file_id FROM payment p JOIN invoice i ON i.id = p.invoice_id
                WHERE p.id = :p AND i.client_id = :c AND p.voided_at IS NULL AND p.proof_file_id IS NOT NULL""")
                .param("p", paymentId).param("c", client).query(UUID.class).optional().orElseThrow(() -> ApiException.notFound("Proof"));
        StoredFile f = files.find(fileId).orElseThrow(() -> ApiException.notFound("Proof"));
        return FileResponses.attachment(f, files.open(fileId));
    }

    @GetMapping("/credit-notes/{noteId}/pdf")
    ResponseEntity<InputStreamResource> creditNotePdf(@PathVariable UUID noteId) {
        UUID client = scope.requireClientId();
        UUID fileId = jdbc.sql("""
                SELECT n.pdf_file_id FROM credit_note n JOIN invoice i ON i.id = n.invoice_id
                WHERE n.id = :n AND i.client_id = :c AND n.pdf_file_id IS NOT NULL""")
                .param("n", noteId).param("c", client).query(UUID.class).optional().orElseThrow(() -> ApiException.notFound("Credit note"));
        StoredFile f = files.find(fileId).orElseThrow(() -> ApiException.notFound("PDF"));
        return FileResponses.attachment(f, files.open(fileId));
    }

    private void requireOwnInvoice(UUID id) {
        UUID client = scope.requireClientId();
        boolean own = jdbc.sql("SELECT count(*) > 0 FROM invoice WHERE id = :id AND client_id = :c AND status <> 'DRAFT'").param("id", id)
                .param("c", client).query(Boolean.class).single();
        if (!own) throw ApiException.notFound("Invoice");
    }

    private List<Line> lines(UUID id) {
        return invoices.lines(id).stream().map(l -> new Line(l.lineNo(), l.description(), l.quantity(), l.unitPrice(), l.discountAmount(), l.taxRate(),
                l.lineTotal())).toList();
    }

    private List<Payment> payments(UUID client, UUID invoiceId) {
        return jdbc.sql("""
                SELECT p.id, p.invoice_id, i.number, p.payment_date, p.amount, p.currency, p.method, p.reference, p.proof_file_id IS NOT NULL AS has_proof
                FROM payment p JOIN invoice i ON i.id = p.invoice_id
                WHERE i.client_id = :c AND p.voided_at IS NULL AND (CAST(:inv AS uuid) IS NULL OR p.invoice_id = :inv)
                ORDER BY p.payment_date DESC, p.recorded_at DESC""").param("c", client).param("inv", invoiceId)
                .query((rs, n) -> new Payment(Db.uuid(rs, "id"), Db.uuid(rs, "invoice_id"), rs.getString("number"), Db.date(rs, "payment_date"),
                        rs.getBigDecimal("amount"), rs.getString("currency"), rs.getString("method"), rs.getString("reference"), rs.getBoolean("has_proof")))
                .list();
    }

    private List<CreditNote> creditNotes(UUID invoiceId) {
        return jdbc.sql("SELECT * FROM credit_note WHERE invoice_id = :id ORDER BY issued_at").param("id", invoiceId)
                .query((rs, n) -> new CreditNote(Db.uuid(rs, "id"), rs.getString("number"), rs.getBigDecimal("amount"), rs.getString("currency"),
                        rs.getString("reason"), Db.instant(rs, "issued_at"), Db.uuid(rs, "pdf_file_id") != null)).list();
    }

    private static InvoiceCard card(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvoiceCard(Db.uuid(rs, "id"), rs.getString("number"), rs.getString("currency"), rs.getString("status"), Db.date(rs, "issue_date"),
                Db.date(rs, "due_date"), rs.getBigDecimal("total"), rs.getBigDecimal("amount_paid"), rs.getBigDecimal("amount_credited"),
                rs.getBigDecimal("balance_due"), rs.getString("project_name"));
    }
}
