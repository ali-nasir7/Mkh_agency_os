package com.mkh.agencyos.clients.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.clients.ClientsApi;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.settings.SettingsApi;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ClientService implements ClientsApi {

    private final JdbcClient jdbc;
    private final SettingsApi settings;
    private final AuditTrail audit;

    ClientService(JdbcClient jdbc, SettingsApi settings, AuditTrail audit) { this.jdbc = jdbc; this.settings = settings; this.audit = audit; }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID create(NewClient c) {
        UUID id = Ids.newId();
        jdbc.sql("""
                INSERT INTO client (id, client_code, name, company, email, phone, country, default_currency, source_lead_id, created_by)
                VALUES (:id, :code, :name, :company, :email, :phone, :country, :cur, :lead, :by)""")
                .param("id", id).param("code", settings.nextNumber("CLIENT")).param("name", c.name().trim()).param("company", blank(c.company()))
                .param("email", blank(c.email())).param("phone", blank(c.phone())).param("country", blank(c.country()))
                .param("cur", c.defaultCurrency() == null ? "PKR" : c.defaultCurrency()).param("lead", c.sourceLeadId())
                .param("by", CurrentUsers.optional().map(CurrentUser::id).orElse(null)).update();
        audit.record("CLIENT_CREATED", "client", id, null, Map.of("name", c.name(), "fromLead", String.valueOf(c.sourceLeadId())));
        audit.activity("client", id, "CREATED", Map.of());
        return id;
    }

    @Override
    public Optional<ClientRef> find(UUID id) {
        return jdbc.sql("SELECT * FROM client WHERE id = :id").param("id", id).query((rs, n) -> new ClientRef(Db.uuid(rs, "id"), rs.getString("client_code"),
                rs.getString("name"), rs.getString("company"), rs.getString("email"), rs.getString("default_currency"),
                rs.getString("address_line1"), rs.getString("address_line2"), rs.getString("city"), rs.getString("country"), rs.getString("tax_number"))).optional();
    }

    @Override
    public Optional<UUID> findBySourceLead(UUID leadId) {
        return jdbc.sql("SELECT id FROM client WHERE source_lead_id = :l").param("l", leadId).query(UUID.class).optional();
    }

    static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
