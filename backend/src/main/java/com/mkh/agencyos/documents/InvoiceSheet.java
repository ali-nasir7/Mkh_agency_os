package com.mkh.agencyos.documents;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Everything printed on an invoice, quotation or credit note. Built by the billing and quotation
 * modules from stored records; the renderer never reads the database.
 *
 * @param items     one text per line item, e.g. "Custom Shopify Store (Next.js)" or "2 × Meta ad creative set"
 * @param totals    red boxes in display order (docs/06 totals rule), at most 4
 *
 * <p>Deliberately has no bank/payment fields: quotations, invoices and credit notes never print banking details
 * (release decision 2026-11). The stationery's bank-details block was removed with it.
 */
public record InvoiceSheet(DocumentKind kind, String number, LocalDate issueDate, LocalDate secondDate,
                           String recipientLine1, String recipientLine2, List<String> items,
                           List<TotalBox> totals, int year) {

    public record TotalBox(String label, String value) { }

    public InvoiceSheet {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(number, "number");
        Objects.requireNonNull(issueDate, "issueDate");
        Objects.requireNonNull(recipientLine1, "recipientLine1");
        items = List.copyOf(items);
        totals = List.copyOf(totals);
        if (totals.isEmpty() || totals.size() > 4) throw new IllegalArgumentException("Between 1 and 4 total boxes are required");
    }
}
