package com.mkh.agencyos.settings.internal;

import com.mkh.agencyos.common.money.CurrencyCode;
import com.mkh.agencyos.settings.SettingsApi;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class SettingsService implements SettingsApi {

    private final JdbcClient jdbc;

    SettingsService(JdbcClient jdbc) { this.jdbc = jdbc; }

    @Override
    public Company company() {
        return jdbc.sql("""
                SELECT legal_name, display_name, email, phone, website, founder_display_name, founder_title, default_tax_rate,
                       quotation_validity_days, invoice_due_days, retainer_draft_lead_days FROM company_settings WHERE id = 1
                """).query((rs, n) -> new Company(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getString(7), rs.getBigDecimal(8), rs.getInt(9), rs.getInt(10), rs.getInt(11))).single();
    }

    @Override
    public Optional<BankDetails> defaultBank(CurrencyCode currency) {
        return jdbc.sql("""
                SELECT id, account_title, bank_name, account_number, iban, swift_code FROM bank_account
                WHERE active AND is_default AND (currency = :c OR currency IS NULL)
                ORDER BY (currency IS NULL) LIMIT 1
                """).param("c", currency.name()).query(SettingsService::bank).optional();
    }

    @Override
    public Optional<BankDetails> bank(UUID id) {
        return jdbc.sql("SELECT id, account_title, bank_name, account_number, iban, swift_code FROM bank_account WHERE id = :id")
                .param("id", id).query(SettingsService::bank).optional();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public String nextNumber(String sequence) {
        record Seq(String prefix, long next, int padding) { }
        Seq s = jdbc.sql("SELECT prefix, next_value, padding FROM document_sequence WHERE name = :n FOR UPDATE")
                .param("n", sequence).query((rs, i) -> new Seq(rs.getString(1), rs.getLong(2), rs.getInt(3))).single();
        jdbc.sql("UPDATE document_sequence SET next_value = next_value + 1 WHERE name = :n").param("n", sequence).update();
        String digits = s.padding() > 0 ? String.format("%0" + s.padding() + "d", s.next()) : Long.toString(s.next());
        return s.prefix() + digits;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserveNumber(String sequence, String number) {
        if (number == null) return;
        String prefix = jdbc.sql("SELECT prefix FROM document_sequence WHERE name = :n FOR UPDATE").param("n", sequence).query(String.class).single();
        if (!number.startsWith(prefix)) return;
        String digits = number.substring(prefix.length());
        if (digits.isEmpty() || digits.length() > 18 || !digits.chars().allMatch(Character::isDigit)) return;
        jdbc.sql("UPDATE document_sequence SET next_value = GREATEST(next_value, :v) WHERE name = :n")
                .param("v", Long.parseLong(digits) + 1).param("n", sequence).update();
    }

    private static BankDetails bank(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new BankDetails(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6));
    }
}
