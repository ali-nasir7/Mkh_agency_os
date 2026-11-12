package com.mkh.agencyos.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

/**
 * Renders the reference documents' own data. The PDFs are written to target/fidelity so the
 * pixel comparison (tools/pdf-fidelity/compare.py, run in CI) can check them against the originals.
 */
class DocumentRendererTest {

    private static final DocumentRenderer RENDERER = new DocumentRenderer();
    /** Anything that looks like banking information. None of it may appear on a quotation, invoice or credit note. */
    private static final java.util.regex.Pattern BANKING = java.util.regex.Pattern.compile(
            "(?i)\\bbank\\b|\\biban\\b|account (title|number|no)|acc holder|\\bswift\\b|habib|\\bhbl\\b|\\bPK\\d{2}[A-Z]{4}");

    static InvoiceSheet referenceQuotation() {
        return new InvoiceSheet(DocumentKind.INVOICE, "210", LocalDate.of(2026, 10, 19), LocalDate.of(2026, 10, 26),
                "FOR MISS", "MR. ABDUL BASIT",
                List.of("Custom Shopify Store (Next.js)", "Creative Graphic Designing", "Product Labeling", "Social Media Accounts Creation", "Product Photography"),
                List.of(new InvoiceSheet.TotalBox("TOTAL", "PKR 65,000"), new InvoiceSheet.TotalBox("Monthly", "PKR 25,000")), 2026);
    }

    private static String text(byte[] pdf) throws IOException {
        try (PDDocument d = Loader.loadPDF(pdf)) { return new PDFTextStripper().getText(d); }
    }

    private static void save(String name, byte[] pdf) throws IOException {
        Path dir = Path.of("target", "fidelity");
        Files.createDirectories(dir);
        Files.write(dir.resolve(name), pdf);
    }

    @Test
    void invoiceCarriesAllDynamicText() throws IOException {
        byte[] pdf = RENDERER.invoice(referenceQuotation());
        save("invoice-java.pdf", pdf);
        String t = text(pdf);
        for (String expected : List.of("INVOICE NO: 210", "19-10-2026", "DUE DATE:", "26-10-2026", "FOR MISS", "MR. ABDUL BASIT",
                "CUSTOM SHOPIFY STORE (NEXT.JS)", "PRODUCT PHOTOGRAPHY", "PKR 65,000", "Monthly",
                "THANK YOU FOR YOUR BUSINESS!", "Page 01")) {
            assertTrue(t.contains(expected), () -> "missing: " + expected + "\n" + t);
        }
    }

    @Test
    void quotationUsesValidUntil() throws IOException {
        InvoiceSheet r = referenceQuotation();
        byte[] pdf = RENDERER.invoice(new InvoiceSheet(DocumentKind.QUOTATION, "7", r.issueDate(), r.secondDate(), r.recipientLine1(),
                r.recipientLine2(), r.items(), r.totals(), r.year()));
        save("quotation-java.pdf", pdf);
        String t = text(pdf);
        assertTrue(t.contains("QUOTATION NO: 7"));
        assertTrue(t.contains("VALID UNTIL:"));
    }

    @Test
    void moreThanFiveItemsContinueOnANewPageWithTotalsOnTheLast() throws IOException {
        List<String> items = new ArrayList<>();
        for (int i = 1; i <= 7; i++) items.add("Item " + i);
        InvoiceSheet r = referenceQuotation();
        byte[] pdf = RENDERER.invoice(new InvoiceSheet(DocumentKind.INVOICE, "211", r.issueDate(), r.secondDate(), "Client", null, items,
                List.of(new InvoiceSheet.TotalBox("TOTAL", "USD 2,450"), new InvoiceSheet.TotalBox("Paid", "USD 1,000"),
                        new InvoiceSheet.TotalBox("Balance", "USD 1,450")), 2026));
        save("invoice-paged-java.pdf", pdf);
        try (PDDocument d = Loader.loadPDF(pdf)) {
            assertEquals(2, d.getNumberOfPages());
            PDFTextStripper s = new PDFTextStripper();
            s.setStartPage(1); s.setEndPage(1);
            String first = s.getText(d);
            s.setStartPage(2); s.setEndPage(2);
            String second = s.getText(d);
            assertTrue(first.contains("ITEM 5") && !first.contains("ITEM 6") && !first.contains("USD 2,450"));
            assertTrue(second.contains("ITEM 7") && second.contains("USD 2,450") && second.contains("Page 02"));
        }
    }

    @Test
    void unsupportedCharactersDoNotBreakTheDocument() throws IOException {
        InvoiceSheet r = referenceQuotation();
        byte[] pdf = RENDERER.invoice(new InvoiceSheet(DocumentKind.INVOICE, "212", r.issueDate(), r.secondDate(), "عبد الباسط", null,
                List.of("Logo ✓ design"), r.totals(), 2026));
        assertTrue(pdf.length > 1000);
    }

    @Test
    void noBankingInformationOnAnyCommercialDocument() throws IOException {
        InvoiceSheet r = referenceQuotation();
        for (DocumentKind kind : List.of(DocumentKind.INVOICE, DocumentKind.QUOTATION, DocumentKind.CREDIT_NOTE)) {
            byte[] pdf = RENDERER.invoice(new InvoiceSheet(kind, "276", r.issueDate(), r.secondDate(), r.recipientLine1(), r.recipientLine2(),
                    r.items(), r.totals(), r.year()));
            String t = text(pdf);
            assertTrue(!BANKING.matcher(t).find(), () -> kind + " PDF contains banking text:\n" + t);
            assertTrue(t.contains(kind.title() + " NO: 276"), () -> kind + " number missing:\n" + t);
        }
    }

    @Test
    void theStoredNumberIsPrintedExactly() throws IOException {
        InvoiceSheet r = referenceQuotation();
        for (String number : List.of("276", "INV-276", "Q/2026/07")) {
            String t = text(RENDERER.invoice(new InvoiceSheet(DocumentKind.QUOTATION, number, r.issueDate(), r.secondDate(), "Client", null,
                    r.items(), r.totals(), r.year())));
            assertTrue(t.contains("QUOTATION NO: " + number), () -> "missing " + number + "\n" + t);
        }
    }

    @Test
    void longDescriptionsManyItemsDiscountAndTotalsRender() throws IOException {
        List<String> items = new ArrayList<>();
        items.add("2 × Full-funnel Meta and Google ads management including creative production, audience research, weekly optimisation and reporting");
        for (int i = 2; i <= 11; i++) items.add(i + " × Service line " + i);
        InvoiceSheet r = referenceQuotation();
        byte[] pdf = RENDERER.invoice(new InvoiceSheet(DocumentKind.INVOICE, "276", r.issueDate(), r.secondDate(), "Client", null, items,
                List.of(new InvoiceSheet.TotalBox("Discount", "PKR 5,000"), new InvoiceSheet.TotalBox("Tax", "PKR 1,800"),
                        new InvoiceSheet.TotalBox("TOTAL", "PKR 96,800"), new InvoiceSheet.TotalBox("Balance", "PKR 96,800")), 2026));
        save("invoice-long-java.pdf", pdf);
        try (PDDocument d = Loader.loadPDF(pdf)) {
            assertEquals(3, d.getNumberOfPages()); // 5 lines per page
            String all = new PDFTextStripper().getText(d);
            for (String e : List.of("FULL-FUNNEL META", "SERVICE LINE 11", "Discount", "PKR 5,000", "Tax", "PKR 96,800", "Balance", "INVOICE NO: 276")) {
                assertTrue(all.contains(e), () -> "missing " + e + "\n" + all);
            }
            assertTrue(!BANKING.matcher(all).find());
        }
    }

    @Test
    void payslipMatchesReferenceFields() throws IOException {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("employeeName", "Ahmed Raza"); f.put("designation", "Graphic Designer"); f.put("cnic", "42101-XXXXXXX-X");
        f.put("employmentType", "Full-Time"); f.put("bank", "HBL"); f.put("totalDays", "31"); f.put("absentDays", "0");
        f.put("employeeId", "EMP-001"); f.put("department", "Design"); f.put("joiningDate", "01-Mar-2025"); f.put("payDate", "31-Oct-2026");
        f.put("accountIban", "PK36 HABB •••• •••• 3456"); f.put("paidDays", "31"); f.put("paymentMode", "Bank Transfer");
        f.put("basicSalary", "50,000"); f.put("houseRent", "20,000"); f.put("conveyance", "5,000"); f.put("medical", "5,000"); f.put("overtime", "");
        f.put("incomeTax", "1,000"); f.put("eobi", "370"); f.put("advanceRecovery", ""); f.put("absentDeduction", ""); f.put("otherDeductions", "");
        f.put("grossEarnings", "80,000"); f.put("totalDeductions", "1,370"); f.put("netPay", "PKR 78,630");
        f.put("preparedByName", "Name: Alina Fatima"); f.put("preparedByTitle", "HR / Administration");
        f.put("signatoryName", "Name: Muhammad Kashan Hamid"); f.put("signatoryTitle", "Founder, MKH Digital Solution Pvt-Ltd");
        byte[] pdf = RENDERER.payslip(new PayslipSheet("October 2026", 2026, AmountInWords.rupees(new java.math.BigDecimal("78630")), f));
        save("payslip-java.pdf", pdf);
        String t = text(pdf);
        assertTrue(t.contains("Salary Slip for the Month of October 2026"));
        assertTrue(t.contains("Conveyance Allowance"));
        assertTrue(t.contains("PKR 78,630"));
        assertTrue(t.contains("Rupees Seventy-Eight Thousand Six Hundred Thirty Only"));
    }

    @Test
    void refusesUnknownPayslipFields() {
        assertThrows(IllegalArgumentException.class, () -> RENDERER.payslip(new PayslipSheet("October 2026", 2026, "x", Map.of("salaryHack", "1"))));
    }
}
