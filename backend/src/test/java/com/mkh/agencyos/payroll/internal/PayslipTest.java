package com.mkh.agencyos.payroll.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.documents.DocumentRenderer;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

/** Payroll V1 sums and the payslip PDF, using the figures of the approved reference (payslip-sample.pdf, October 2026). */
class PayslipTest {

    static BigDecimal d(String v) { return new BigDecimal(v); }

    /** Reference: basic 50,000 + house rent 20,000 + conveyance 5,000 + medical 5,000; income tax 1,000 + EOBI 370. */
    static PayslipFigures reference() {
        return new PayslipFigures(d("50000"), d("20000"), d("5000"), d("5000"), null, d("1000"), d("370"), null, null, null);
    }

    static PayrollService.Payslip payslip(PayslipFigures f, UUID supersedes) {
        return new PayrollService.Payslip(UUID.randomUUID(), UUID.randomUUID(), LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31), "DRAFT",
                supersedes, supersedes == null ? null : "Typo", null, "Ahmed Raza", "EMP-001", "Graphic Designer", "Design", "FULL_TIME",
                LocalDate.of(2025, 3, 1), "HBL", "Bank Transfer", 31, 0, f, "Alina Fatima", "HR / Administration", "Muhammad Kashan Hamid",
                "Founder, MKH Digital Solution Pvt-Ltd", null, null, 0, Instant.now());
    }

    @Test
    void referenceFiguresAddUpExactly() {
        PayslipFigures f = reference();
        assertThat(f.grossEarnings()).isEqualByComparingTo("80000");
        assertThat(f.totalDeductions()).isEqualByComparingTo("1370");
        assertThat(f.netPay()).isEqualByComparingTo("78630");
        f.requireIssuable();
    }

    @Test
    void paisaAreKeptAndNeverRounded() {
        PayslipFigures f = new PayslipFigures(d("45000.50"), null, d("1234.25"), null, d("100.10"), d("999.99"), null, null, d("0.01"), null);
        assertThat(f.grossEarnings()).isEqualByComparingTo("46334.85");
        assertThat(f.totalDeductions()).isEqualByComparingTo("1000.00");
        assertThat(f.netPay()).isEqualByComparingTo("45334.85");
    }

    @Test
    void refusesNegativeTooPreciseOrUnpayableFigures() {
        assertThatThrownBy(() -> new PayslipFigures(d("-1"), null, null, null, null, null, null, null, null, null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.fieldErrors().get(0).field()).isEqualTo("basicSalary"));
        assertThatThrownBy(() -> new PayslipFigures(d("1.005"), null, null, null, null, null, null, null, null, null)).isInstanceOf(ApiException.class);
        PayslipFigures over = new PayslipFigures(d("1000"), null, null, null, null, d("1000.01"), null, null, null, null);
        assertThatThrownBy(over::requireIssuable).isInstanceOf(ApiException.class);
        PayslipFigures noBasic = new PayslipFigures(null, d("1000"), null, null, null, null, null, null, null, null);
        assertThatThrownBy(noBasic::requireIssuable)
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.fieldErrors().get(0).field()).isEqualTo("basicSalary"));
    }

    @Test
    void pdfShowsEveryReferenceValueAndNoCnicOrIban() throws IOException {
        byte[] pdf = new DocumentRenderer().payslip(PayslipPdf.sheet(payslip(reference(), null)));
        Path dir = Path.of("target", "fidelity");
        Files.createDirectories(dir);
        Files.write(dir.resolve("payslip-payroll-java.pdf"), pdf);
        String t;
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            t = new PDFTextStripper().getText(doc);
        }
        for (String e : List.of("October 2026", "Ahmed Raza", "Graphic Designer", "EMP-001", "Design", "Full-Time", "01-Mar-2025", "31-Oct-2026", "HBL",
                "Bank Transfer", "50,000", "20,000", "5,000", "1,000", "370", "80,000", "1,370", "PKR 78,630",
                "Rupees Seventy-Eight Thousand Six Hundred Thirty Only", "Name: Alina Fatima", "HR / Administration", "Name: Muhammad Kashan Hamid")) {
            assertThat(t).as("payslip text").contains(e);
        }
        assertThat(t).doesNotContainPattern("\\d{5}-\\d{7}-\\d").doesNotContainPattern("(?i)PK\\d{2}\\s?[A-Z]{4}");
    }

    @Test
    void namesTheFileAfterEmployeeMonthAndCorrection() {
        assertThat(PayslipPdf.fileName(payslip(reference(), null))).isEqualTo("Payslip-EMP-001-2026-10.pdf");
        assertThat(PayslipPdf.fileName(payslip(reference(), UUID.randomUUID()))).isEqualTo("Payslip-EMP-001-2026-10-corrected.pdf");
    }
}
