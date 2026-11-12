package com.mkh.agencyos.audit;

import java.util.Map;
import java.util.UUID;

/**
 * Append-only security and financial audit log (SEC-08). Values are sanitised: keys that look
 * like secrets are dropped before storing.
 */
public interface AuditTrail {

    void record(String action, String entityType, Object entityId, Map<String, ?> before, Map<String, ?> after);

    default void record(String action, String entityType, Object entityId) {
        record(action, entityType, entityId, null, null);
    }

    /** Business timeline event (not security audit), shown on entity timelines (A-11). */
    void activity(String entityType, UUID entityId, String type, Map<String, ?> payload);
}
