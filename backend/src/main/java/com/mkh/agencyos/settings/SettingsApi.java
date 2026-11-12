package com.mkh.agencyos.settings;

import com.mkh.agencyos.common.money.CurrencyCode;
import java.math.BigDecimal;
import java.util.Optional;

/** Company configuration other modules read (never hardcoded, MP §6.H, A-09). */
public interface SettingsApi {

    record Company(String legalName, String displayName, String email, String phone, String website, String founderDisplayName,
                   String founderTitle, BigDecimal defaultTaxRate, int quotationValidityDays, int invoiceDueDays, int retainerDraftLeadDays) { }

    record BankDetails(java.util.UUID id, String accountTitle, String bankName, String accountNumber, String iban, String swiftCode) { }

    Company company();

    /** Default active bank account for a currency, falling back to the currency-neutral default. */
    Optional<BankDetails> defaultBank(CurrencyCode currency);

    Optional<BankDetails> bank(java.util.UUID id);

    /**
     * Next number of a document sequence, taken under a row lock in the caller's transaction so numbers
     * have no gaps or duplicates. Names: INVOICE, QUOTATION, CREDIT_NOTE, CLIENT, PROJECT, RETAINER, EMPLOYEE, GROWTH_PARTNER.
     */
    String nextNumber(String sequence);

    /** Allowed shape of a document number typed by a user (invoice/quotation): 1-20 of letters, digits, - / _ . */
    java.util.regex.Pattern DOCUMENT_NUMBER = java.util.regex.Pattern.compile("[A-Za-z0-9][A-Za-z0-9/_.-]{0,19}");

    /**
     * Records that {@code number} was chosen by hand for {@code sequence}: when it is the sequence prefix followed by
     * a value at or beyond the counter, the counter moves past it so automatic numbering never repeats it.
     * Lower or non-matching numbers leave the counter alone. Runs in the caller's transaction.
     */
    void reserveNumber(String sequence, String number);
}
