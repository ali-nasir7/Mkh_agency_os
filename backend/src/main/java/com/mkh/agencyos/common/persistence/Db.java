package com.mkh.agencyos.common.persistence;

import com.mkh.agencyos.common.error.ApiException;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Small helpers for JdbcClient-based repositories. */
public final class Db {
    private Db() { }

    public static UUID uuid(ResultSet rs, String col) throws SQLException { return rs.getObject(col, UUID.class); }

    public static Instant instant(ResultSet rs, String col) throws SQLException {
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toInstant();
    }

    public static LocalDate date(ResultSet rs, String col) throws SQLException { return rs.getObject(col, LocalDate.class); }

    public static BigDecimal decimal(ResultSet rs, String col) throws SQLException { return rs.getBigDecimal(col); }

    public static Integer integer(ResultSet rs, String col) throws SQLException {
        int v = rs.getInt(col);
        return rs.wasNull() ? null : v;
    }

    /** Optimistic locking for version-checked updates: zero rows updated means someone else changed the record. */
    public static void requireUpdated(int rows) {
        if (rows == 0) throw ApiException.conflict("STALE_VERSION", "Someone else changed this record. Reload it and try again.");
    }

    public static void requireFound(int rows, String what) {
        if (rows == 0) throw ApiException.notFound(what);
    }

    /** Escapes LIKE wildcards in user search text. */
    public static String like(String q) {
        if (q == null || q.isBlank()) return null;
        return "%" + q.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
