package com.mkh.agencyos.leads.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.clients.ClientsApi;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.leads.LeadsApi;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lead rules (MP §6.D): pipeline transitions, history, duplicates (P-11), conversion (A-07). */
@Service
@Transactional
class LeadService implements LeadsApi {

    enum Status { NEW, CONTACTED, QUALIFIED, PROPOSAL_SENT, NEGOTIATION, WON, LOST }

    private static final Set<Status> CLOSED = EnumSet.of(Status.WON, Status.LOST);

    record Duplicate(UUID id, String name, String company, String email, String status, String reason) { }

    private final JdbcClient jdbc;
    private final ClientsApi clients;
    private final AuditTrail audit;

    LeadService(JdbcClient jdbc, ClientsApi clients, AuditTrail audit) { this.jdbc = jdbc; this.clients = clients; this.audit = audit; }

    static String normalisePhone(String phone) {
        if (phone == null) return null;
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return null;
        if (digits.startsWith("00")) digits = digits.substring(2);
        if (digits.startsWith("0") && digits.length() == 11) digits = "92" + digits.substring(1); // Pakistani local mobile → international
        return digits.length() > 20 ? digits.substring(digits.length() - 20) : digits;
    }

    /** Same email, same phone, or same company with a very similar name. */
    @Transactional(readOnly = true)
    List<Duplicate> findDuplicates(String email, String phone, String company, String name, UUID excludeId) {
        return jdbc.sql("""
                SELECT id, name, company, email, status,
                  CASE WHEN CAST(:email AS text) IS NOT NULL AND lower(email) = lower(:email) THEN 'Same email'
                       WHEN CAST(:phone AS text) IS NOT NULL AND phone_normalized = :phone THEN 'Same phone'
                       ELSE 'Same company, similar name' END AS reason
                FROM lead
                WHERE (CAST(:exclude AS uuid) IS NULL OR id <> :exclude) AND (
                  (CAST(:email AS text) IS NOT NULL AND lower(email) = lower(:email))
                  OR (CAST(:phone AS text) IS NOT NULL AND phone_normalized = :phone)
                  OR (CAST(:company AS text) IS NOT NULL AND lower(company) = lower(:company) AND similarity(name, :name) > 0.8))
                ORDER BY created_at LIMIT 10""")
                .param("email", blank(email)).param("phone", normalisePhone(phone)).param("company", blank(company)).param("name", name == null ? "" : name)
                .param("exclude", excludeId)
                .query((rs, n) -> new Duplicate(Db.uuid(rs, "id"), rs.getString("name"), rs.getString("company"), rs.getString("email"), rs.getString("status"), rs.getString("reason"))).list();
    }

    void changeStatus(UUID leadId, Status to, String note, String lostReason, Integer version) {
        Status from = Status.valueOf(jdbc.sql("SELECT status FROM lead WHERE id = :id FOR UPDATE").param("id", leadId).query(String.class)
                .optional().orElseThrow(() -> ApiException.notFound("Lead")));
        if (from == to) return;
        if (to == Status.LOST && (lostReason == null || lostReason.isBlank())) throw ApiException.field("lostReason", "Say why the lead was lost.");
        if (from == Status.WON) throw ApiException.invalid("LEAD_CLOSED", "A won lead cannot change status.");
        int rows = jdbc.sql("UPDATE lead SET status = :to, lost_reason = :lr, version = version + 1 WHERE id = :id AND (CAST(:v AS int) IS NULL OR version = :v)")
                .param("to", to.name()).param("lr", to == Status.LOST ? lostReason.trim() : null).param("id", leadId).param("v", version).update();
        Db.requireUpdated(rows);
        history(leadId, from.name(), to.name(), note);
    }

    void history(UUID leadId, String from, String to, String note) {
        jdbc.sql("INSERT INTO lead_status_history (id, lead_id, from_status, to_status, changed_by, note) VALUES (:id, :l, :f, :t, :by, :note)")
                .param("id", Ids.newId()).param("l", leadId).param("f", from).param("t", to).param("by", CurrentUsers.optional().map(CurrentUser::id).orElse(null))
                .param("note", note).update();
        audit.activity("lead", leadId, "STATUS_CHANGED", Map.of("from", String.valueOf(from), "to", to));
    }

    /** Creates the client from the lead (once) and records the conversion. */
    UUID convert(UUID leadId, String currency) {
        record L(String name, String company, String email, String phone, String country, UUID converted, String budgetCurrency) { }
        L l = jdbc.sql("SELECT name, company, email, phone, country, converted_client_id, budget_currency FROM lead WHERE id = :id FOR UPDATE")
                .param("id", leadId).query((rs, n) -> new L(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getObject(6, UUID.class), rs.getString(7))).optional().orElseThrow(() -> ApiException.notFound("Lead"));
        if (l.converted() != null) return l.converted();
        String cur = currency != null ? currency : (l.budgetCurrency() != null ? l.budgetCurrency() : "PKR");
        UUID clientId = clients.create(new ClientsApi.NewClient(l.name(), l.company(), l.email(), l.phone(), l.country(), cur, leadId));
        jdbc.sql("UPDATE lead SET converted_client_id = :c, converted_at = :now, version = version + 1 WHERE id = :id")
                .param("c", clientId).param("now", java.sql.Timestamp.from(Instant.now())).param("id", leadId).update();
        audit.activity("lead", leadId, "CONVERTED", Map.of("clientId", clientId.toString()));
        audit.record("LEAD_CONVERTED", "lead", leadId, null, Map.of("clientId", clientId.toString()));
        return clientId;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LeadRef> find(UUID id) {
        return jdbc.sql("SELECT id, name, company, email, phone, country, status, converted_client_id, assigned_employee_id FROM lead WHERE id = :id")
                .param("id", id).query((rs, n) -> new LeadRef(Db.uuid(rs, "id"), rs.getString("name"), rs.getString("company"), rs.getString("email"),
                        rs.getString("phone"), rs.getString("country"), rs.getString("status"),
                        Db.uuid(rs, "converted_client_id"), Db.uuid(rs, "assigned_employee_id"))).optional();
    }

    @Override
    public void proposalSent(UUID leadId) {
        String s = jdbc.sql("SELECT status FROM lead WHERE id = :id").param("id", leadId).query(String.class).optional().orElse(null);
        if (s != null && Set.of("NEW", "CONTACTED", "QUALIFIED").contains(s)) changeStatus(leadId, Status.PROPOSAL_SENT, "Quotation sent", null, null);
    }

    @Override
    public UUID convertAndWin(UUID leadId, String currency) {
        UUID clientId = convert(leadId, currency);
        String s = jdbc.sql("SELECT status FROM lead WHERE id = :id").param("id", leadId).query(String.class).single();
        if (!s.equals("WON")) {
            jdbc.sql("UPDATE lead SET status = 'WON', lost_reason = NULL, version = version + 1 WHERE id = :id").param("id", leadId).update();
            history(leadId, s, "WON", "Quotation accepted");
        }
        return clientId;
    }

    static boolean isClosed(String status) { return CLOSED.contains(Status.valueOf(status)); }

    static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    static String lower(String s) { return s == null ? null : s.toLowerCase(Locale.ROOT); }
}
