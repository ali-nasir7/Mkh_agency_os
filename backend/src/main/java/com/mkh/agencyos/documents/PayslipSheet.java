package com.mkh.agencyos.documents;

import java.util.Map;

/**
 * Payslip content (template ready, not connected in V1: X-13). Field keys are the slot names in
 * {@code layouts/payslip.json}. Blank amount fields print "—" as on the reference.
 */
public record PayslipSheet(String month, int year, String netPayInWords, Map<String, String> fields) {
    public PayslipSheet {
        fields = Map.copyOf(fields);
    }
}
