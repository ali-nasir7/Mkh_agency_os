package com.mkh.agencyos.documents;

import com.mkh.agencyos.documents.internal.LayoutSpec;
import com.mkh.agencyos.documents.internal.StationeryPdf;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Set;

/** Renders documents that reproduce the owner's reference PDFs (C-31, docs/06). Thread-safe. */
public final class DocumentRenderer {

    private static final Set<String> PAYSLIP_CONSTANT_SLOTS = Set.of("subtitle", "conveyanceLabel", "netPayWords", "footerCopyright", "footerPage");

    private final LayoutSpec invoiceSpec;
    private final LayoutSpec payslipSpec;

    public DocumentRenderer() {
        this.invoiceSpec = load("/documents/layouts/invoice.json");
        this.payslipSpec = load("/documents/layouts/payslip.json");
    }

    public byte[] invoice(InvoiceSheet sheet) {
        try (StationeryPdf pdf = new StationeryPdf(invoiceSpec)) {
            LayoutSpec.Lines lines = invoiceSpec.lines();
            int perPage = lines.baselines().size();
            int pages = Math.max(1, (sheet.items().size() + perPage - 1) / perPage);
            for (int p = 0; p < pages; p++) {
                pdf.newPage();
                pdf.slot("title", sheet.kind().title(), null);
                pdf.slot("number", sheet.kind().title() + " NO: " + sheet.number(), null);
                pdf.slot("issueDate", MoneyText.date(sheet.issueDate()), null);
                if (sheet.kind().secondDateLabel() != null && sheet.secondDate() != null) {
                    double end = pdf.slot("secondDateLabel", sheet.kind().secondDateLabel() + " ", null);
                    pdf.slot("secondDate", MoneyText.date(sheet.secondDate()), end);
                }
                pdf.slot("recipientLine1", sheet.recipientLine1(), null);
                if (sheet.recipientLine2() != null && !sheet.recipientLine2().isBlank()) pdf.slot("recipientLine2", sheet.recipientLine2(), null);
                List<String> pageItems = sheet.items().subList(p * perPage, Math.min(sheet.items().size(), (p + 1) * perPage));
                for (int r = 0; r < pageItems.size(); r++) {
                    String text = lines.uppercase() ? pageItems.get(r).toUpperCase(java.util.Locale.ROOT) : pageItems.get(r);
                    pdf.text(lines.font(), lines.size(), lines.color(), lines.x(), lines.baselines().get(r), text, "left", lines.maxWidth(), lines.minSize());
                }
                if (p == pages - 1) drawTotals(pdf, sheet.totals());
                pdf.slot("thankYou", invoiceSpec.constant("thankYou"), null);
                pdf.slot("thankYouSub", invoiceSpec.constant("thankYouSub"), null);
                pdf.slot("footerCopyright", invoiceSpec.constant("footerCopyright").replace("{year}", Integer.toString(sheet.year())), null);
                pdf.slot("footerPage", invoiceSpec.constant("footerPage").replace("{page}", String.format("%02d", p + 1)), null);
            }
            return pdf.toBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Invoice PDF rendering failed", e);
        }
    }

    private void drawTotals(StationeryPdf pdf, List<InvoiceSheet.TotalBox> boxes) throws IOException {
        LayoutSpec.Box b = invoiceSpec.totals();
        for (int i = 0; i < boxes.size() && i < b.maxBoxes(); i++) {
            double top = b.firstTop() + i * b.step();
            pdf.fillRect(b.x0(), top, b.x1(), top + b.height(), b.fill());
            InvoiceSheet.TotalBox box = boxes.get(i);
            double labelEnd = pdf.text(b.labelFont(), b.labelSize(), b.labelColor(), b.labelX(), top + b.labelBaselineOffset(), box.label(), "left", null, b.labelSize());
            double room = b.valueRightX() - labelEnd - 8;
            pdf.text(b.valueFont(), b.valueSize(), b.valueColor(), b.valueRightX(), top + b.valueBaselineOffset(), box.value(), "right", room, b.valueMinSize());
        }
    }

    public byte[] payslip(PayslipSheet sheet) {
        try (StationeryPdf pdf = new StationeryPdf(payslipSpec)) {
            pdf.newPage();
            pdf.slot("subtitle", payslipSpec.constant("subtitle").replace("{month}", sheet.month()), null);
            pdf.slot("conveyanceLabel", payslipSpec.constant("conveyanceLabel"), null);
            pdf.slot("netPayWords", payslipSpec.constant("netPayWords").replace("{words}", sheet.netPayInWords()), null);
            pdf.slot("footerCopyright", payslipSpec.constant("footerCopyright").replace("{year}", Integer.toString(sheet.year())), null);
            pdf.slot("footerPage", payslipSpec.constant("footerPage").replace("{page}", "01"), null);
            for (var e : sheet.fields().entrySet()) {
                if (PAYSLIP_CONSTANT_SLOTS.contains(e.getKey()) || !payslipSpec.hasSlot(e.getKey())) {
                    throw new IllegalArgumentException("Unknown payslip field " + e.getKey());
                }
                String v = e.getValue() == null || e.getValue().isBlank() ? payslipSpec.constant("emptyAmount") : e.getValue();
                pdf.slot(e.getKey(), v, null);
            }
            return pdf.toBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Payslip PDF rendering failed", e);
        }
    }

    private static LayoutSpec load(String path) {
        try (InputStream in = DocumentRenderer.class.getResourceAsStream(path)) {
            if (in == null) throw new IllegalStateException("Missing " + path);
            return LayoutSpec.read(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
