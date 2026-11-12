package com.mkh.agencyos.payroll.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;

/**
 * Regression for "FROM payslip pWHERE (CAST(? AS uuid) ..." (BadSqlGrammarException): the read queries are checked
 * as the exact strings the service sends. PayrollPostgresIT executes them against PostgreSQL.
 */
class PayrollSqlTest {

    private static final Map<String, String> QUERIES = Map.of("GET", PayrollService.GET_SQL, "LOCK", PayrollService.LOCK_SQL,
            "LIST", PayrollService.LIST_SQL, "OWN", PayrollService.OWN_SQL);

    /** A clause keyword glued to the token before it, e.g. "pWHERE", "1)AND", "'ISSUED')ORDER". */
    private static final Pattern GLUED = Pattern.compile("[A-Za-z0-9_)'](WHERE|AND|ORDER|FOR|LIMIT|FROM)\\b");

    @Test
    void noClauseIsGluedToThePreviousToken() {
        QUERIES.forEach((name, sql) -> {
            assertThat(GLUED.matcher(sql).find()).as(name + ": " + sql).isFalse();
            assertThat(sql).as(name).doesNotContain("\n").doesNotContain("  ").contains("FROM payslip p WHERE ");
        });
    }

    @Test
    void theListQueryHasEveryFilterAndTheOrdering() {
        String sql = PayrollService.LIST_SQL;
        assertThat(sql).contains(" WHERE (CAST(:emp AS uuid) IS NULL OR p.employee_user_id = :emp)")
                .contains(" AND (CAST(:m AS date) IS NULL OR p.period_month = :m)")
                .contains(" AND (CAST(:s AS varchar) IS NULL OR p.status = :s)")
                .endsWith(" ORDER BY p.period_month DESC, p.employee_name, p.created_at DESC LIMIT 500");
        // exactly the named parameters the service binds
        var parsed = NamedParameterUtils.parseSqlStatement(sql);
        assertThat(NamedParameterUtils.buildValueArray(parsed, new org.springframework.jdbc.core.namedparam.MapSqlParameterSource(
                Map.of("emp", "e", "m", "m", "s", "s")), null)).hasSize(6);
        assertThat(NamedParameterUtils.substituteNamedParameters(parsed, null)).doesNotContain(":").contains("FROM payslip p WHERE (CAST(? AS uuid)");
    }

    @Test
    void ownAndLockQueriesAreScoped() {
        assertThat(PayrollService.OWN_SQL).contains("WHERE p.employee_user_id = :me AND p.status IN ('ISSUED','SUPERSEDED')")
                .endsWith("ORDER BY p.period_month DESC, (p.status = 'SUPERSEDED'), p.issued_at DESC, p.created_at DESC");
        assertThat(PayrollService.LOCK_SQL).endsWith("WHERE p.id = :id FOR UPDATE OF p");
        assertThat(PayrollService.GET_SQL).endsWith("WHERE p.id = :id");
        assertThat(List.of(PayrollService.GET_SQL, PayrollService.LOCK_SQL, PayrollService.LIST_SQL, PayrollService.OWN_SQL))
                .allMatch(s -> s.contains("AS superseded_by_id FROM payslip p WHERE"));
    }
}
