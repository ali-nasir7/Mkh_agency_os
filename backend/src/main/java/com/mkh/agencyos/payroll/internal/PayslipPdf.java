package com.mkh.agencyos.payroll.internal;

import com.mkh.agencyos.documents.AmountInWords;
import com.mkh.agencyos.documents.MoneyText;
import com.mkh.agencyos.documents.PayslipSheet;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Maps a stored payslip onto the slots of the approved template (documents/layouts/payslip.json), formatted as on
 * payslip-sample.pdf: "50,000", "PKR 78,630", "31-Oct-2026", "Rupees ... Only". A zero line prints "—" like the
 * reference's empty lines. CNIC and IBAN are never stored, so their boxes always print "—".
 */
final class PayslipPdf {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);

    private PayslipPdf() { }

    static PayslipSheet sheet(PayrollService.Payslip p) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("employeeName", p.employeeName());
        f.put("designation", p.designation());
        f.put("cnic", "");
        f.put("employmentType", employmentType(p.employmentType()));
        f.put("bank", nz(p.bankName()));
        f.put("totalDays", Integer.toString(p.totalDays()));
        f.put("absentDays", Integer.toString(p.absentDays()));
        f.put("employeeId", p.employeeCode());
        f.put("department", nz(p.department()));
        f.put("joiningDate", p.joiningDate() == null ? "" : DAY.format(p.joiningDate()));
        f.put("payDate", DAY.format(p.payDate()));
        f.put("accountIban", "");
        f.put("paidDays", Integer.toString(p.totalDays() - p.absentDays()));
        f.put("paymentMode", nz(p.paymentMode()));
        PayslipFigures m = p.figures();
        f.put("basicSalary", line(m.basicSalary()));
        f.put("houseRent", line(m.houseRent()));
        f.put("conveyance", line(m.conveyance()));
        f.put("medical", line(m.medical()));
        f.put("overtime", line(m.overtime()));
        f.put("incomeTax", line(m.incomeTax()));
        f.put("eobi", line(m.eobi()));
        f.put("advanceRecovery", line(m.advanceRecovery()));
        f.put("absentDeduction", line(m.absentDeduction()));
        f.put("otherDeductions", line(m.otherDeductions()));
        f.put("grossEarnings", MoneyText.amount(m.grossEarnings()));
        f.put("totalDeductions", MoneyText.amount(m.totalDeductions()));
        f.put("netPay", "PKR " + MoneyText.amount(m.netPay()));
        f.put("preparedByName", p.preparedByName() == null || p.preparedByName().isBlank() ? "" : "Name: " + p.preparedByName());
        f.put("preparedByTitle", nz(p.preparedByTitle()));
        f.put("signatoryName", p.signatoryName() == null || p.signatoryName().isBlank() ? "" : "Name: " + p.signatoryName());
        f.put("signatoryTitle", nz(p.signatoryTitle()));
        return new PayslipSheet(MONTH.format(p.periodMonth()), p.payDate().getYear(), AmountInWords.rupees(m.netPay()), f);
    }

    static String monthLabel(LocalDate month) { return MONTH.format(month); }

    static String fileName(PayrollService.Payslip p) {
        return "Payslip-" + p.employeeCode() + "-" + p.periodMonth().toString().substring(0, 7) + (p.supersedesId() == null ? "" : "-corrected") + ".pdf";
    }

    private static String line(BigDecimal v) { return v.signum() == 0 ? "" : MoneyText.amount(v); }

    private static String nz(String s) { return s == null ? "" : s; }

    static String employmentType(String code) {
        return switch (code) {
            case "FULL_TIME" -> "Full-Time";
            case "PART_TIME" -> "Part-Time";
            case "CONTRACT" -> "Contract";
            case "INTERN" -> "Intern";
            default -> code;
        };
    }
}
