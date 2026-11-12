package com.mkh.agencyos.projects.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.projects.ProjectsApi;
import com.mkh.agencyos.settings.SettingsApi;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ProjectService implements ProjectsApi {

    private final JdbcClient jdbc;
    private final SettingsApi settings;
    private final AuditTrail audit;

    ProjectService(JdbcClient jdbc, SettingsApi settings, AuditTrail audit) { this.jdbc = jdbc; this.settings = settings; this.audit = audit; }

    @Override
    public Optional<ProjectRef> find(UUID id) {
        return jdbc.sql("SELECT id, project_code, name, client_id, status, project_manager_id FROM project WHERE id = :id").param("id", id)
                .query((rs, n) -> new ProjectRef(Db.uuid(rs, "id"), rs.getString("project_code"), rs.getString("name"), Db.uuid(rs, "client_id"),
                        rs.getString("status"), Db.uuid(rs, "project_manager_id"))).optional();
    }

    @Override
    public boolean canView(UUID projectId, CurrentUser u) {
        if (u.can(Perm.PROJECT_MANAGE_ALL)) return find(projectId).isPresent();
        return u.can(Perm.WORK_VIEW_OWN) && isMember(projectId, u.id());
    }

    @Override
    public boolean canManage(UUID projectId, CurrentUser u) {
        if (u.can(Perm.PROJECT_MANAGE_ALL)) return find(projectId).isPresent();
        return jdbc.sql("SELECT count(*) > 0 FROM project_member WHERE project_id = :p AND user_id = :u AND project_role = 'MANAGER'")
                .param("p", projectId).param("u", u.id()).query(Boolean.class).single();
    }

    @Override
    public boolean isMember(UUID projectId, UUID userId) {
        return jdbc.sql("SELECT count(*) > 0 FROM project_member WHERE project_id = :p AND user_id = :u").param("p", projectId).param("u", userId)
                .query(Boolean.class).single();
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public UUID create(NewProject p) {
        UUID id = Ids.newId();
        UUID by = CurrentUsers.optional().map(CurrentUser::id).orElse(null);
        jdbc.sql("""
                INSERT INTO project (id, project_code, client_id, service_id, name, description, project_manager_id, start_date, expected_delivery_date,
                  budget, budget_currency, source_quotation_id, created_by)
                VALUES (:id, :code, :client, :svc, :name, :desc, :pm, :start, :due, :budget, :cur, :q, :by)""")
                .param("id", id).param("code", settings.nextNumber("PROJECT")).param("client", p.clientId()).param("svc", p.serviceId())
                .param("name", p.name().trim()).param("desc", p.description()).param("pm", p.projectManagerId()).param("start", p.startDate())
                .param("due", p.expectedDeliveryDate()).param("budget", p.budget()).param("cur", p.budget() == null ? null : p.budgetCurrency())
                .param("q", p.sourceQuotationId()).param("by", by).update();
        if (p.projectManagerId() != null) {
            jdbc.sql("INSERT INTO project_member (project_id, user_id, project_role, added_by) VALUES (:p, :u, 'MANAGER', :by)")
                    .param("p", id).param("u", p.projectManagerId()).param("by", by).update();
        }
        jdbc.sql("INSERT INTO project_status_history (id, project_id, from_status, to_status, changed_by, note) VALUES (:id, :p, NULL, 'PLANNING', :by, 'Created')")
                .param("id", Ids.newId()).param("p", id).param("by", by).update();
        audit.activity("project", id, "CREATED", Map.of("name", p.name()));
        return id;
    }
}
