package com.mkh.agencyos.settings.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.Perm;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/settings")
class SettingsController {

    record CompanyDto(@NotBlank @Size(max = 160) String legalName, @NotBlank @Size(max = 160) String displayName,
                      @Size(max = 160) String addressLine1, @Size(max = 160) String addressLine2, @Size(max = 80) String city,
                      @Size(max = 80) String country, @Email @Size(max = 254) String email, @Size(max = 40) String phone,
                      @Size(max = 120) String website, @NotBlank @Size(max = 120) String founderDisplayName,
                      @NotBlank @Size(max = 120) String founderTitle,
                      @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal defaultTaxRate,
                      @Min(1) @Max(365) int quotationValidityDays, @Min(0) @Max(365) int invoiceDueDays,
                      @Min(0) @Max(28) int retainerDraftLeadDays, int version) { }
    record BankDto(UUID id, @NotBlank @Size(max = 80) String label, @NotBlank @Size(max = 160) String accountTitle,
                   @NotBlank @Size(max = 160) String bankName, @NotBlank @Size(max = 40) String accountNumber,
                   @Size(max = 40) String iban, @Size(max = 20) String swiftCode, @Pattern(regexp = "PKR|USD|CAD|AED") String currency,
                   boolean isDefault, boolean active) { }
    record SequenceDto(String name, String prefix, long nextValue, int padding) { }
    record SequenceUpdate(@Min(1) long nextValue) { }
    record CurrencyDto(String code, String name, String symbol) { }
    record RefItem(UUID id, String name, boolean active, int sortOrder) { }
    record RefWrite(@NotBlank @Size(max = 80) String name, boolean active, int sortOrder) { }

    private static final Map<String, String> REF_TABLES = Map.of("lead-sources", "lead_source", "departments", "department", "expense-categories", "expense_category");
    private static final Set<String> EDITABLE_SEQUENCES = Set.of("INVOICE", "QUOTATION", "CREDIT_NOTE");

    private final JdbcClient jdbc;
    private final AuditTrail audit;

    SettingsController(JdbcClient jdbc, AuditTrail audit) { this.jdbc = jdbc; this.audit = audit; }

    @GetMapping("/company")
    @PreAuthorize("hasAnyAuthority('" + Perm.COMPANY_SETTINGS_MANAGE + "','" + Perm.FINANCE_VIEW + "')")
    CompanyDto company() {
        return jdbc.sql("""
                SELECT legal_name, display_name, address_line1, address_line2, city, country, email, phone, website, founder_display_name,
                       founder_title, default_tax_rate, quotation_validity_days, invoice_due_days, retainer_draft_lead_days, version
                FROM company_settings WHERE id = 1""")
                .query((rs, n) -> new CompanyDto(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
                        rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10), rs.getString(11), rs.getBigDecimal(12), rs.getInt(13),
                        rs.getInt(14), rs.getInt(15), rs.getInt(16))).single();
    }

    @PutMapping("/company")
    @PreAuthorize(Perm.HAS + Perm.COMPANY_SETTINGS_MANAGE + Perm.END)
    @Transactional
    CompanyDto updateCompany(@Valid @RequestBody CompanyDto b) {
        CompanyDto before = company();
        Db.requireUpdated(jdbc.sql("""
                UPDATE company_settings SET legal_name=:ln, display_name=:dn, address_line1=:a1, address_line2=:a2, city=:city, country=:country,
                  email=:email, phone=:phone, website=:web, founder_display_name=:fdn, founder_title=:ft, default_tax_rate=:tax,
                  quotation_validity_days=:qv, invoice_due_days=:due, retainer_draft_lead_days=:rd, version = version + 1
                WHERE id = 1 AND version = :v""")
                .param("ln", b.legalName()).param("dn", b.displayName()).param("a1", b.addressLine1()).param("a2", b.addressLine2())
                .param("city", b.city()).param("country", b.country()).param("email", b.email()).param("phone", b.phone()).param("web", b.website())
                .param("fdn", b.founderDisplayName()).param("ft", b.founderTitle()).param("tax", b.defaultTaxRate())
                .param("qv", b.quotationValidityDays()).param("due", b.invoiceDueDays()).param("rd", b.retainerDraftLeadDays()).param("v", b.version()).update());
        audit.record("COMPANY_SETTINGS_CHANGED", "company_settings", 1, Map.of("defaultTaxRate", before.defaultTaxRate(), "legalName", before.legalName()),
                Map.of("defaultTaxRate", b.defaultTaxRate(), "legalName", b.legalName()));
        return company();
    }

    @GetMapping("/bank-accounts")
    @PreAuthorize("hasAnyAuthority('" + Perm.COMPANY_SETTINGS_MANAGE + "','" + Perm.FINANCE_VIEW + "')")
    List<BankDto> banks() {
        return jdbc.sql("SELECT id, label, account_title, bank_name, account_number, iban, swift_code, currency, is_default, active FROM bank_account ORDER BY active DESC, label")
                .query((rs, n) -> new BankDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
                        rs.getString(7), rs.getString(8), rs.getBoolean(9), rs.getBoolean(10))).list();
    }

    @PostMapping("/bank-accounts")
    @PreAuthorize(Perm.HAS + Perm.BANK_ACCOUNT_MANAGE + Perm.END)
    @Transactional
    BankDto saveBank(@Valid @RequestBody BankDto b) {
        UUID id = b.id() == null ? Ids.newId() : b.id();
        if (b.isDefault()) {
            jdbc.sql("UPDATE bank_account SET is_default = false WHERE COALESCE(currency,'***') = COALESCE(:c,'***') AND id <> :id")
                    .param("c", b.currency()).param("id", id).update();
        }
        jdbc.sql("""
                INSERT INTO bank_account (id, label, account_title, bank_name, account_number, iban, swift_code, currency, is_default, active)
                VALUES (:id, :label, :title, :bank, :num, :iban, :swift, :c, :def, :active)
                ON CONFLICT (id) DO UPDATE SET label = EXCLUDED.label, account_title = EXCLUDED.account_title, bank_name = EXCLUDED.bank_name,
                  account_number = EXCLUDED.account_number, iban = EXCLUDED.iban, swift_code = EXCLUDED.swift_code, currency = EXCLUDED.currency,
                  is_default = EXCLUDED.is_default, active = EXCLUDED.active""")
                .param("id", id).param("label", b.label()).param("title", b.accountTitle()).param("bank", b.bankName()).param("num", b.accountNumber())
                .param("iban", b.iban()).param("swift", b.swiftCode()).param("c", b.currency()).param("def", b.isDefault()).param("active", b.active()).update();
        audit.record("BANK_ACCOUNT_SAVED", "bank_account", id, null, Map.of("label", b.label(), "bank", b.bankName()));
        return banks().stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
    }

    @GetMapping("/sequences")
    @PreAuthorize(Perm.HAS + Perm.COMPANY_SETTINGS_MANAGE + Perm.END)
    List<SequenceDto> sequences() {
        return jdbc.sql("SELECT name, prefix, next_value, padding FROM document_sequence ORDER BY name")
                .query((rs, n) -> new SequenceDto(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getInt(4))).list();
    }

    /** Numbers can only move forward, so an already used number can never be issued twice. */
    @PutMapping("/sequences/{name}")
    @PreAuthorize(Perm.HAS + Perm.COMPANY_SETTINGS_MANAGE + Perm.END)
    @Transactional
    SequenceDto updateSequence(@PathVariable String name, @Valid @RequestBody SequenceUpdate b) {
        if (!EDITABLE_SEQUENCES.contains(name)) throw ApiException.notFound("Number sequence");
        long current = jdbc.sql("SELECT next_value FROM document_sequence WHERE name = :n FOR UPDATE").param("n", name).query(Long.class).single();
        if (b.nextValue() < current) throw ApiException.field("nextValue", "The next number can only be raised (currently " + current + ").");
        jdbc.sql("UPDATE document_sequence SET next_value = :v WHERE name = :n").param("v", b.nextValue()).param("n", name).update();
        audit.record("SEQUENCE_CHANGED", "document_sequence", name, Map.of("nextValue", current), Map.of("nextValue", b.nextValue()));
        return sequences().stream().filter(s -> s.name().equals(name)).findFirst().orElseThrow();
    }

    @GetMapping("/currencies")
    @PreAuthorize(Perm.HAS + Perm.WORK_VIEW_OWN + Perm.END) // staff only; portal accounts have no use for reference lists (C-33)
    List<CurrencyDto> currencies() {
        return jdbc.sql("SELECT code, name, symbol FROM currency WHERE active ORDER BY CASE code WHEN 'PKR' THEN 0 ELSE 1 END, code")
                .query((rs, n) -> new CurrencyDto(rs.getString(1), rs.getString(2), rs.getString(3))).list();
    }

    @GetMapping("/{kind}")
    @PreAuthorize(Perm.HAS + Perm.WORK_VIEW_OWN + Perm.END) // lead sources were open to referral partners; Growth Partners are clients now (C-33)
    List<RefItem> reference(@PathVariable String kind) {
        String table = refTable(kind);
        String order = table.equals("lead_source") ? "sort_order, name" : "name";
        String sortCol = table.equals("lead_source") ? "sort_order" : "0";
        return jdbc.sql("SELECT id, name, active, " + sortCol + " AS s FROM " + table + " ORDER BY active DESC, " + order)
                .query((rs, n) -> new RefItem(rs.getObject(1, UUID.class), rs.getString(2), rs.getBoolean(3), rs.getInt(4))).list();
    }

    @PostMapping("/{kind}")
    @PreAuthorize(Perm.HAS + Perm.REFERENCE_DATA_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    RefItem createReference(@PathVariable String kind, @Valid @RequestBody RefWrite b) {
        String table = refTable(kind);
        UUID id = Ids.newId();
        boolean sorted = table.equals("lead_source");
        jdbc.sql("INSERT INTO " + table + " (id, name, active" + (sorted ? ", sort_order" : "") + ") VALUES (:id, :name, :active" + (sorted ? ", :s" : "") + ")")
                .param("id", id).param("name", b.name().trim()).param("active", b.active()).param("s", b.sortOrder()).update();
        return new RefItem(id, b.name().trim(), b.active(), b.sortOrder());
    }

    @PutMapping("/{kind}/{id}")
    @PreAuthorize(Perm.HAS + Perm.REFERENCE_DATA_MANAGE + Perm.END)
    @Transactional
    RefItem updateReference(@PathVariable String kind, @PathVariable UUID id, @Valid @RequestBody RefWrite b) {
        String table = refTable(kind);
        boolean sorted = table.equals("lead_source");
        Db.requireFound(jdbc.sql("UPDATE " + table + " SET name = :name, active = :active" + (sorted ? ", sort_order = :s" : "") + " WHERE id = :id")
                .param("id", id).param("name", b.name().trim()).param("active", b.active()).param("s", b.sortOrder()).update(), "Item");
        return new RefItem(id, b.name().trim(), b.active(), b.sortOrder());
    }

    private static String refTable(String kind) {
        String t = REF_TABLES.get(kind);
        if (t == null) throw ApiException.notFound("Settings section");
        return t;
    }
}
