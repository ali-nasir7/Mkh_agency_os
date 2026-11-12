package com.mkh.agencyos.audit.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.common.web.Csv;
import com.mkh.agencyos.common.web.PageResponse;
import com.mkh.agencyos.common.web.Paging;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only audit log viewer (MP §12, C-35). The log is append-only in the database (trigger), so there is no write
 * endpoint here. Held by Founder and Executive through AUDIT_LOG_VIEW (C-34). The stored before/after JSON never
 * contains secrets: AuditTrail callers pass only business fields, and IP addresses are stored as hashes.
 */
@RestController
@RequestMapping("/api/v1/audit")
@PreAuthorize(Perm.HAS + Perm.AUDIT_LOG_VIEW + Perm.END)
class AuditLogController {

    record Entry(long id, Instant occurredAt, UUID actorId, String actorName, String actorProfile, String action, String entityType,
                 String entityId, String requestId, String before, String after) { }
    record Facets(List<String> actions, List<String> entityTypes) { }

    static final String FROM = """
            FROM audit_log a LEFT JOIN app_user u ON u.id = a.actor_user_id
            WHERE (CAST(:action AS text) IS NULL OR a.action = :action)
              AND (CAST(:etype AS text) IS NULL OR a.entity_type = :etype)
              AND (CAST(:eid AS text) IS NULL OR a.entity_id = :eid)
              AND (CAST(:actor AS uuid) IS NULL OR a.actor_user_id = :actor)
              AND (CAST(:from AS timestamptz) IS NULL OR a.occurred_at >= :from)
              AND (CAST(:to AS timestamptz) IS NULL OR a.occurred_at < :to)
              AND (CAST(:q AS text) IS NULL OR a.action ILIKE :q OR u.full_name ILIKE :q OR a.entity_id ILIKE :q)
            """;

    private final JdbcClient jdbc;

    AuditLogController(JdbcClient jdbc) { this.jdbc = jdbc; }

    @GetMapping
    PageResponse<Entry> list(@RequestParam(required = false) String action, @RequestParam(required = false) String entityType,
                             @RequestParam(required = false) String entityId, @RequestParam(required = false) UUID actorId,
                             @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                             @RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
                             @RequestParam(required = false) Integer size) {
        validate(from, to);
        int[] w = Paging.window(page, size);
        long total = bind(jdbc.sql("SELECT count(*) " + FROM), action, entityType, entityId, actorId, from, to, q).query(Long.class).single();
        List<Entry> rows = bind(jdbc.sql("SELECT " + COLUMNS + FROM + "ORDER BY a.occurred_at DESC, a.id DESC LIMIT :lim OFFSET :off"), action, entityType, entityId,
                actorId, from, to, q).param("lim", w[1]).param("off", w[2]).query(AuditLogController::row).list();
        return new PageResponse<>(rows, w[0], w[1], total, (int) Math.ceil(total / (double) w[1]));
    }

    /** Distinct actions and entity types, for the viewer's filter drop-downs. */
    @GetMapping("/facets")
    Facets facets() {
        return new Facets(jdbc.sql("SELECT DISTINCT action FROM audit_log ORDER BY action").query(String.class).list(),
                jdbc.sql("SELECT DISTINCT entity_type FROM audit_log WHERE entity_type IS NOT NULL ORDER BY entity_type").query(String.class).list());
    }

    /** CSV of the filtered log, capped at 10,000 rows. */
    @GetMapping("/export")
    ResponseEntity<byte[]> export(@RequestParam(required = false) String action, @RequestParam(required = false) String entityType,
                                  @RequestParam(required = false) String entityId, @RequestParam(required = false) UUID actorId,
                                  @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                                  @RequestParam(required = false) String q) {
        validate(from, to);
        List<Entry> rows = bind(jdbc.sql("SELECT " + COLUMNS + FROM + "ORDER BY a.occurred_at DESC, a.id DESC LIMIT 10000"), action, entityType, entityId, actorId,
                from, to, q).query(AuditLogController::row).list();
        List<List<Object>> out = new ArrayList<>();
        for (Entry e : rows) {
            out.add(java.util.Arrays.asList(e.id(), e.occurredAt(), e.actorName(), e.actorProfile(), e.action(), e.entityType(), e.entityId(),
                    e.requestId(), e.before(), e.after()));
        }
        return Csv.download("audit-log.csv", List.of("Id", "Time (UTC)", "Actor", "Profile", "Action", "Entity type", "Entity id", "Request id",
                "Before", "After"), out);
    }

    static final String COLUMNS = """
            a.id, a.occurred_at, a.actor_user_id, u.full_name, a.actor_profile, a.action, a.entity_type, a.entity_id, a.request_id,
                   a.before_data::text AS before_data, a.after_data::text AS after_data
            """;

    private static void validate(LocalDate from, LocalDate to) {
        if (from != null && to != null && to.isBefore(from)) throw ApiException.field("to", "The end date is before the start date.");
    }

    private static JdbcClient.StatementSpec bind(JdbcClient.StatementSpec s, String action, String entityType, String entityId, UUID actor,
                                                 LocalDate from, LocalDate to, String q) {
        return s.param("action", blank(action)).param("etype", blank(entityType)).param("eid", blank(entityId)).param("actor", actor)
                .param("from", from == null ? null : java.sql.Timestamp.from(from.atStartOfDay(BusinessClock.ZONE).toInstant()))
                .param("to", to == null ? null : java.sql.Timestamp.from(to.plusDays(1).atStartOfDay(BusinessClock.ZONE).toInstant()))
                .param("q", Db.like(q));
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static Entry row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Entry(rs.getLong("id"), rs.getTimestamp("occurred_at").toInstant(), rs.getObject("actor_user_id", UUID.class), rs.getString("full_name"),
                rs.getString("actor_profile"), rs.getString("action"), rs.getString("entity_type"), rs.getString("entity_id"), rs.getString("request_id"),
                rs.getString("before_data"), rs.getString("after_data"));
    }
}
