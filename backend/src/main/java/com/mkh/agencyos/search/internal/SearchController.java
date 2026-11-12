package com.mkh.agencyos.search.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Global search (SRCH-01). Each result group is included only if the caller may open that kind of
 * record, and rows are scoped the same way the module's own list is (docs/05 §4): a Standard employee
 * finds only their projects, tasks, assigned leads and related clients; a Growth Partner (client portal) only its own
 * client's projects and issued invoices, with portal links.
 */
@RestController
@RequestMapping("/api/v1/search")
@Transactional(readOnly = true)
class SearchController {

    record Hit(String kind, UUID id, String title, String subtitle, String link) { }

    private static final int PER_GROUP = 6;

    private final JdbcClient jdbc;

    SearchController(JdbcClient jdbc) { this.jdbc = jdbc; }

    @GetMapping
    List<Hit> search(@RequestParam String q) {
        String term = q == null ? "" : q.trim();
        if (term.length() < 2) throw ApiException.field("q", "Type at least 2 characters.");
        if (term.length() > 100) throw ApiException.field("q", "Search text is too long.");
        CurrentUser me = CurrentUsers.require();
        String like = Db.like(term);
        boolean all = me.can(Perm.GLOBAL_SEARCH_ALL);
        List<Hit> hits = new ArrayList<>();

        if (me.isGrowthPartner()) {
            String client = "(SELECT client_id FROM growth_partner_profile WHERE user_id = :me)";
            if (me.can(Perm.PORTAL_PROJECT_VIEW)) hits.addAll(find("PROJECT", """
                    SELECT p.id, p.name, p.project_code || ' · ' || p.status, '/portal/projects/' || p.id FROM project p
                    WHERE p.client_id IN\s""" + client + " AND (p.name ILIKE :q OR p.project_code ILIKE :q) ORDER BY p.updated_at DESC LIMIT :n", like, me));
            if (me.can(Perm.PORTAL_BILLING_VIEW)) hits.addAll(find("INVOICE", """
                    SELECT i.id, 'Invoice ' || i.number, i.status || ' · ' || i.currency || ' ' || i.total, '/portal/invoices/' || i.id FROM invoice i
                    WHERE i.client_id IN\s""" + client + " AND i.status <> 'DRAFT' AND i.number ILIKE :q ORDER BY i.issue_date DESC LIMIT :n", like, me));
            return hits;
        }
        if (me.can(Perm.LEAD_MANAGE_ALL) || me.can(Perm.LEAD_WORK_ASSIGNED)) {
            String scope = me.can(Perm.LEAD_MANAGE_ALL) ? "" : " AND l.assigned_employee_id = :me";
            hits.addAll(find("LEAD", """
                    SELECT l.id, l.name, COALESCE(l.company, l.email, '') || ' · ' || l.status, '/leads/' || l.id FROM lead l
                    WHERE (l.name ILIKE :q OR l.company ILIKE :q OR l.email ILIKE :q OR l.phone ILIKE :q)""" + scope + " ORDER BY l.updated_at DESC LIMIT :n", like, me));
        }
        if (all || me.can(Perm.CLIENT_MANAGE) || me.can(Perm.CLIENT_VIEW_RELATED)) {
            String scope = all || me.can(Perm.CLIENT_MANAGE) ? "" : """
                     AND (c.id IN (SELECT p.client_id FROM project p JOIN project_member m ON m.project_id = p.id WHERE m.user_id = :me)
                          OR c.source_lead_id IN (SELECT id FROM lead WHERE assigned_employee_id = :me))""";
            hits.addAll(find("CLIENT", """
                    SELECT c.id, c.name, c.client_code || COALESCE(' · ' || c.company, ''), '/clients/' || c.id FROM client c
                    WHERE (c.name ILIKE :q OR c.company ILIKE :q OR c.email ILIKE :q OR c.client_code ILIKE :q)""" + scope + " ORDER BY c.name LIMIT :n", like, me));
        }
        if (me.can(Perm.PROJECT_MANAGE_ALL) || me.can(Perm.WORK_VIEW_OWN)) {
            String scope = me.can(Perm.PROJECT_MANAGE_ALL) ? "" : " AND p.id IN (SELECT project_id FROM project_member WHERE user_id = :me)";
            hits.addAll(find("PROJECT", """
                    SELECT p.id, p.name, p.project_code || ' · ' || p.status, '/projects/' || p.id FROM project p
                    WHERE (p.name ILIKE :q OR p.project_code ILIKE :q)""" + scope + " ORDER BY p.updated_at DESC LIMIT :n", like, me));
            String taskScope = me.can(Perm.TASK_MANAGE_ALL) ? ""
                    : " AND (t.assignee_id = :me OR t.project_id IN (SELECT project_id FROM project_member WHERE user_id = :me))";
            hits.addAll(find("TASK", """
                    SELECT t.id, t.title, p.name || ' · ' || t.status, '/projects/' || t.project_id || '/tasks/' || t.id FROM task t JOIN project p ON p.id = t.project_id
                    WHERE t.title ILIKE :q""" + taskScope + " ORDER BY t.updated_at DESC LIMIT :n", like, me));
        }
        if (me.can(Perm.QUOTATION_MANAGE) || me.can(Perm.FINANCE_VIEW)) {
            hits.addAll(find("QUOTATION", """
                    SELECT q.id, COALESCE('Quotation ' || q.number, 'Draft quotation') || ' · ' || q.title, COALESCE(c.name, l.name) || ' · ' || q.status,
                      '/sales/quotations/' || q.id
                    FROM quotation q LEFT JOIN client c ON c.id = q.client_id LEFT JOIN lead l ON l.id = q.lead_id
                    WHERE q.number ILIKE :q OR q.title ILIKE :q OR c.name ILIKE :q OR l.name ILIKE :q ORDER BY q.created_at DESC LIMIT :n""", like, me));
        }
        if (me.can(Perm.FINANCE_VIEW)) {
            hits.addAll(find("INVOICE", """
                    SELECT i.id, COALESCE('Invoice ' || i.number, 'Draft invoice'), c.name || ' · ' || i.status || ' · ' || i.currency || ' ' || i.total,
                      '/billing/invoices/' || i.id
                    FROM invoice i JOIN client c ON c.id = i.client_id
                    WHERE i.number ILIKE :q OR c.name ILIKE :q OR c.company ILIKE :q ORDER BY i.created_at DESC LIMIT :n""", like, me));
        }
        if (me.can(Perm.EMPLOYEE_VIEW_ALL)) {
            hits.addAll(find("EMPLOYEE", """
                    SELECT u.id, u.full_name, COALESCE(e.designation, '') || ' · ' || u.status, '/team/employees/' || u.id
                    FROM app_user u LEFT JOIN employee_profile e ON e.user_id = u.id
                    WHERE u.role = 'EMPLOYEE' AND (u.full_name ILIKE :q OR u.email ILIKE :q OR e.designation ILIKE :q) ORDER BY u.full_name LIMIT :n""", like, me));
        }
        if (me.can(Perm.GROWTH_PARTNER_MANAGE)) {
            hits.addAll(find("GROWTH_PARTNER", """
                    SELECT u.id, u.full_name, g.partner_code || ' · ' || c.name, '/team/growth-partners?q=' || g.partner_code
                    FROM app_user u JOIN growth_partner_profile g ON g.user_id = u.id JOIN client c ON c.id = g.client_id
                    WHERE u.full_name ILIKE :q OR u.email ILIKE :q OR c.name ILIKE :q OR g.partner_code ILIKE :q ORDER BY u.full_name LIMIT :n""", like, me));
        }
        return hits;
    }

    private List<Hit> find(String kind, String sql, String like, CurrentUser me) {
        return jdbc.sql(sql).param("q", like).param("me", me.id()).param("n", PER_GROUP)
                .query((rs, n) -> new Hit(kind, rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4))).list();
    }
}
