package com.mkh.agencyos.payroll.internal;

import com.mkh.agencyos.common.error.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * The money lines of the approved payslip template (payslip-sample.pdf), as entered by the Founder.
 * Payroll V1 computes no salary, tax or attendance rules: it only adds the entered lines up, exactly as the
 * database check constraints require (gross = earnings, deductions = sum, net = gross - deductions).
 */
record PayslipFigures(BigDecimal basicSalary, BigDecimal houseRent, BigDecimal conveyance, BigDecimal medical, BigDecimal overtime,
                      BigDecimal incomeTax, BigDecimal eobi, BigDecimal advanceRecovery, BigDecimal absentDeduction, BigDecimal otherDeductions) {

    static final BigDecimal MAX = new BigDecimal("999999999999.99");

    PayslipFigures {
        basicSalary = check("basicSalary", basicSalary);
        houseRent = check("houseRent", houseRent);
        conveyance = check("conveyance", conveyance);
        medical = check("medical", medical);
        overtime = check("overtime", overtime);
        incomeTax = check("incomeTax", incomeTax);
        eobi = check("eobi", eobi);
        advanceRecovery = check("advanceRecovery", advanceRecovery);
        absentDeduction = check("absentDeduction", absentDeduction);
        otherDeductions = check("otherDeductions", otherDeductions);
    }

    BigDecimal grossEarnings() { return basicSalary.add(houseRent).add(conveyance).add(medical).add(overtime); }

    BigDecimal totalDeductions() { return incomeTax.add(eobi).add(advanceRecovery).add(absentDeduction).add(otherDeductions); }

    BigDecimal netPay() { return grossEarnings().subtract(totalDeductions()); }

    /** Refuses figures that cannot be issued; a draft may be saved before it is complete. */
    void requireIssuable() {
        if (basicSalary.signum() <= 0) throw ApiException.field("basicSalary", "Enter the basic salary.");
        if (netPay().signum() < 0) throw ApiException.field("totalDeductions", "Deductions are larger than the gross earnings.");
    }

    private static BigDecimal check(String field, BigDecimal v) {
        if (v == null) return BigDecimal.ZERO.setScale(2);
        if (v.signum() < 0) throw ApiException.field(field, "Amounts cannot be negative.");
        if (v.scale() > 2 && v.stripTrailingZeros().scale() > 2) throw ApiException.field(field, "Use at most 2 decimal places.");
        if (v.compareTo(MAX) > 0) throw ApiException.field(field, "This amount is too large.");
        return v.setScale(2, RoundingMode.UNNECESSARY);
    }
}
