package com.mkh.agencyos.growthpartners.internal;

import jakarta.validation.constraints.NotNull;

import com.mkh.agencyos.common.web.Paging;

import com.mkh.agencyos.audit.AuditTrail;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.web.PageResponse;
import com.mkh.agencyos.settings.SettingsApi;
import com.mkh.agencyos.users.AccountAdministration;
import com.mkh.agencyos.users.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Map;
import java.util.List;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Growth Partner accounts (C-33): portal logins for a client. Each account belongs to exactly one client,
 * fixed at invitation, and the portal only ever shows that client's data. Managed by the Founder and the
 * Executive (GROWTH_PARTNER_MANAGE).
 */
@RestController
@RequestMapping("/api/v1/growth-partners")
class GrowthPartnerController {

    record PartnerRow(UUID id, String fullName, String email, String phone, String partnerCode, UUID clientId, String clientName,
                      String clientCode, String status, Instant lastLoginAt, Instant createdAt, String notes) { }
    record InviteRequest(@NotBlank @Size(max = 120) String fullName, @NotBlank @Email @Size(max = 254) String email, @Size(max = 40) String phone,
                         @NotNull UUID clientId) { }
    record UpdateRequest(@NotBlank @Size(max = 120) String fullName, @Size(max = 40) String phone, @Size(max = 2000) String notes) { }
    record SuspendRequest(@Size(max = 300) String reason) { }

    static final String SELECT = """
            SELECT u.id, u.full_name, u.email, u.phone, g.partner_code, g.client_id, c.name AS client_name, c.client_code, u.status,
              u.last_login_at, u.created_at, g.notes
            FROM app_user u JOIN growth_partner_profile g ON g.user_id = u.id JOIN client c ON c.id = g.client_id
            """;

    private final JdbcClient jdbc;
    private final AccountAdministration accounts;
    private final SettingsApi settings;
    private final AuditTrail audit;

    GrowthPartnerController(JdbcClient jdbc, AccountAdministration accounts, SettingsApi settings, AuditTrail audit) {
        this.jdbc = jdbc; this.accounts = accounts; this.settings = settings; this.audit = audit;
    }

    @GetMapping
    @PreAuthorize(Perm.HAS + Perm.GROWTH_PARTNER_MANAGE + Perm.END)
    PageResponse<PartnerRow> list(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
                                  @RequestParam(required = false) UUID clientId, @RequestParam(required = false) Integer page,
                                  @RequestParam(required = false) Integer size) {
        int[] w = Paging.window(page, size);
        String where = "\n" + """
                WHERE (CAST(:q AS text) IS NULL OR u.full_name ILIKE :q OR u.email ILIKE :q OR c.name ILIKE :q OR c.company ILIKE :q OR g.partner_code ILIKE :q)
                   AND (CAST(:status AS text) IS NULL OR u.status = :status)
                   AND (CAST(:client AS uuid) IS NULL OR g.client_id = :client)""";
        long total = jdbc.sql("SELECT count(*) FROM app_user u JOIN growth_partner_profile g ON g.user_id = u.id JOIN client c ON c.id = g.client_id" + where)
                .param("q", Db.like(q)).param("status", status).param("client", clientId).query(Long.class).single();
        List<PartnerRow> rows = jdbc.sql(SELECT + where + " ORDER BY c.name, u.full_name LIMIT :lim OFFSET :off").param("q", Db.like(q))
                .param("status", status).param("client", clientId).param("lim", w[1]).param("off", w[2]).query(GrowthPartnerController::row).list();
        return new PageResponse<>(rows, w[0], w[1], total, (int) Math.ceil(total / (double) w[1]));
    }

    @GetMapping("/{id}")
    @PreAuthorize(Perm.HAS + Perm.GROWTH_PARTNER_MANAGE + Perm.END)
    PartnerRow get(@PathVariable UUID id) { return load(id); }

    @PostMapping("/invitations")
    @PreAuthorize(Perm.HAS + Perm.GROWTH_PARTNER_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    PartnerRow invite(@Valid @RequestBody InviteRequest b) {
        String clientStatus = jdbc.sql("SELECT status FROM client WHERE id = :c").param("c", b.clientId()).query(String.class).optional()
                .orElseThrow(() -> ApiException.field("clientId", "Client not found."));
        if (!"ACTIVE".equals(clientStatus)) throw ApiException.field("clientId", "The client is inactive. Reactivate the client first.");
        UUID id = accounts.invite(new AccountAdministration.NewAccount(b.email(), b.fullName(), Role.GROWTH_PARTNER, null), CurrentUsers.require().id());
        accounts.updateName(id, b.fullName(), b.phone());
        jdbc.sql("INSERT INTO growth_partner_profile (user_id, partner_code, client_id) VALUES (:id, :code, :client)")
                .param("id", id).param("code", settings.nextNumber("GROWTH_PARTNER")).param("client", b.clientId()).update();
        audit.record("GROWTH_PARTNER_INVITED", "user", id, null, Map.of("clientId", b.clientId().toString()));
        audit.activity("client", b.clientId(), "PORTAL_ACCOUNT_INVITED", Map.of("userId", id.toString(), "name", b.fullName()));
        return load(id);
    }

    /** The client of an account never changes: moving a login between clients would expose the new client's data to the old contact. */
    @PutMapping("/{id}")
    @PreAuthorize(Perm.HAS + Perm.GROWTH_PARTNER_MANAGE + Perm.END)
    @Transactional
    PartnerRow update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest b) {
        load(id);
        accounts.updateName(id, b.fullName(), b.phone());
        jdbc.sql("UPDATE growth_partner_profile SET notes = :notes, version = version + 1 WHERE user_id = :id")
                .param("notes", b.notes()).param("id", id).update();
        return load(id);
    }

    @PostMapping("/{id}/suspend")
    @PreAuthorize(Perm.HAS + Perm.GROWTH_PARTNER_MANAGE + Perm.END)
    @Transactional
    PartnerRow suspend(@PathVariable UUID id, @Valid @RequestBody(required = false) SuspendRequest b) {
        load(id);
        accounts.suspend(id, CurrentUsers.require().id(), b == null ? null : b.reason());
        return load(id);
    }

    @PostMapping("/{id}/reactivate")
    @PreAuthorize(Perm.HAS + Perm.GROWTH_PARTNER_MANAGE + Perm.END)
    @Transactional
    PartnerRow reactivate(@PathVariable UUID id) {
        load(id);
        accounts.reactivate(id, CurrentUsers.require().id());
        return load(id);
    }

    @PostMapping("/{id}/reinvite")
    @PreAuthorize(Perm.HAS + Perm.GROWTH_PARTNER_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void reinvite(@PathVariable UUID id) {
        load(id);
        accounts.reinvite(id, CurrentUsers.require().id());
    }

    private PartnerRow load(UUID id) {
        return jdbc.sql(SELECT + " WHERE u.id = :id").param("id", id).query(GrowthPartnerController::row).optional()
                .orElseThrow(() -> ApiException.notFound("Growth Partner"));
    }

    static PartnerRow row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new PartnerRow(Db.uuid(rs, "id"), rs.getString("full_name"), rs.getString("email"), rs.getString("phone"), rs.getString("partner_code"),
                Db.uuid(rs, "client_id"), rs.getString("client_name"), rs.getString("client_code"), rs.getString("status"), Db.instant(rs, "last_login_at"),
                Db.instant(rs, "created_at"), rs.getString("notes"));
    }
}
