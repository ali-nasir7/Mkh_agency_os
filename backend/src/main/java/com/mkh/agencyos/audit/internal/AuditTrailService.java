package com.mkh.agencyos.audit.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Tokens;
import com.mkh.agencyos.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.ObjectMapper;

@Service
class AuditTrailService implements AuditTrail {

    private static final Set<String> SECRET_MARKERS = Set.of("password", "token", "secret", "otp", "code", "hash", "cookie", "authorization", "iban", "cnic");

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    AuditTrailService(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void record(String action, String entityType, Object entityId, Map<String, ?> before, Map<String, ?> after) {
        Optional<CurrentUser> actor = CurrentUsers.optional();
        HttpServletRequest req = currentRequest();
        jdbc.sql("""
                INSERT INTO audit_log (actor_user_id, actor_profile, action, entity_type, entity_id, request_id, ip_hash, user_agent, before_data, after_data)
                VALUES (:actor, :profile, :action, :type, :id, :rid, :ip, :ua, CAST(:before AS jsonb), CAST(:after AS jsonb))
                """)
                .param("actor", actor.map(CurrentUser::id).orElse(null))
                .param("profile", actor.map(CurrentUser::profile).orElse(null))
                .param("action", action)
                .param("type", entityType)
                .param("id", entityId == null ? null : entityId.toString())
                .param("rid", MDC.get(RequestIdFilter.MDC_KEY))
                .param("ip", req == null ? null : Tokens.sha256(clientIp(req)))
                .param("ua", req == null ? null : truncate(req.getHeader("User-Agent"), 300))
                .param("before", toJson(before))
                .param("after", toJson(after))
                .update();
    }

    @Override
    public void activity(String entityType, UUID entityId, String type, Map<String, ?> payload) {
        jdbc.sql("""
                INSERT INTO activity_event (id, entity_type, entity_id, type, actor_user_id, payload)
                VALUES (:id, :et, :eid, :type, :actor, CAST(:payload AS jsonb))
                """)
                .param("id", Ids.newId())
                .param("et", entityType)
                .param("eid", entityId)
                .param("type", type)
                .param("actor", CurrentUsers.optional().map(CurrentUser::id).orElse(null))
                .param("payload", payload == null ? "{}" : toJson(payload))
                .update();
    }

    String toJson(Map<String, ?> data) {
        if (data == null) return null;
        return json.writeValueAsString(sanitise(data));
    }

    static Map<String, Object> sanitise(Map<String, ?> data) {
        Map<String, Object> clean = new LinkedHashMap<>();
        data.forEach((k, v) -> {
            String key = k.toLowerCase(Locale.ROOT);
            if (SECRET_MARKERS.stream().noneMatch(key::contains)) clean.put(k, v);
        });
        return clean;
    }

    static String clientIp(HttpServletRequest req) {
        return req.getRemoteAddr();
    }

    private static HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest() : null;
    }

    private static String truncate(String s, int max) {
        return s == null ? null : s.substring(0, Math.min(max, s.length()));
    }
}
