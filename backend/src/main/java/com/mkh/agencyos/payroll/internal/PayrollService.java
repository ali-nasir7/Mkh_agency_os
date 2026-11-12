package com.mkh.agencyos.payroll.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.documents.DocumentRenderer;
import com.mkh.agencyos.files.FileCategory;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.notifications.InAppNotifications;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Payroll V1: monthly payslips the Founder prepares and issues. Access is decided by the controller
 * (PAYROLL_MANAGE for everything, PAYSLIP_VIEW_OWN for the signed-in employee's own issued payslips only).
 * Audit entries carry ids and the period, never salary figures.
 */
@Service
@Transactional
class PayrollService {

    /** A payslip row. {@code figures} are the entered lines; totals are derived from them (and checked by the database). */
    record Payslip(UUID id, UUID employeeUserId, LocalDate periodMonth, LocalDate payDate, String status, UUID supersedesId, String correctionReason,
                   UUID supersededById, String employeeName, String employeeCode, String designation, String department, String employmentType,
                   LocalDate joiningDate, String bankName, String paymentMode, int totalDays, int absentDays, PayslipFigures figures,
                   String preparedByName, String preparedByTitle, String signatoryName, String signatoryTitle, UUID pdfFileId, Instant issuedAt,
                   int version, Instant createdAt) { }

    /** What the Founder types. Employee details are copied from the employee profile on every draft save. */
    record Draft(UUID employeeUserId, YearMonth month, LocalDate payDate, int totalDays, int absentDays, String bankName, String paymentMode,
                 PayslipFigures figures, String preparedByName, String preparedByTitle, String signatoryName, String signatoryTitle) { }

    private record Employee(String name, String code, String designation, String department, String employmentType, LocalDate joiningDate) { }

    private final JdbcClient jdbc;
    private final DocumentRenderer renderer;
    private final FileStore files;
    private final AuditTrail audit;
    private final InAppNotifications notifications;

    PayrollService(JdbcClient jdbc, DocumentRenderer renderer, FileStore files, AuditTrail audit, InAppNotifications notifications) {
        this.jdbc = jdbc; this.renderer = renderer; this.files = files; this.audit = audit; this.notifications = notifications;
    }

    // ---- drafts ----------------------------------------------------------------------------------

    UUID create(Draft d) {
        validate(d);
        LocalDate month = d.month().atDay(1);
        if (exists(d.employeeUserId(), month, "ISSUED")) {
            throw ApiException.invalid("PAYSLIP_ALREADY_ISSUED", "A payslip for " + PayslipPdf.monthLabel(month) + " was already issued. Use Correct on it instead.");
        }
        if (exists(d.employeeUserId(), month, "DRAFT")) {
            throw ApiException.invalid("PAYSLIP_DRAFT_EXISTS", "There is already a draft payslip for this employee and month. Edit it instead.");
        }
        UUID id = Ids.newId();
        insert(id, d, null, null);
        audit.record("PAYSLIP_DRAFT_CREATED", "payslip", id, null, Map.of("employeeId", d.employeeUserId().toString(), "month", d.month().toString()));
        return id;
    }

    void update(UUID id, int version, Draft d) {
        Payslip p = lock(id);
        if (!p.status().equals("DRAFT")) throw ApiException.invalid("PAYSLIP_ISSUED", "Issued payslips cannot be edited. Use Correct to issue a corrected one.");
        if (p.version() != version) throw ApiException.conflict("STALE_VERSION", "Someone else changed this payslip. Reload it and try again.");
        if (!p.employeeUserId().equals(d.employeeUserId()) || !p.periodMonth().equals(d.month().atDay(1))) {
            throw ApiException.invalid("PAYSLIP_IDENTITY_FIXED", "The employee and month of a payslip cannot change. Delete the draft and start a new one.");
        }
        validate(d);
        Employee e = employee(d.employeeUserId());
        PayslipFigures m = d.figures();
        Db.requireUpdated(jdbc.sql("""
                UPDATE payslip SET pay_date = :pay, employee_name = :name, employee_code = :code, designation = :des, department = :dept,
                  employment_type = :et, joining_date = :jd, bank_name = :bank, payment_mode = :mode, total_days = :td, absent_days = :ad,
                  basic_salary = :b, house_rent = :hr, conveyance = :cv, medical = :md, overtime = :ot, income_tax = :it, eobi = :eo,
                  advance_recovery = :ar, absent_deduction = :abd, other_deductions = :od, gross_earnings = :g, total_deductions = :t, net_pay = :n,
                  prepared_by_name = :pbn, prepared_by_title = :pbt, signatory_name = :sn, signatory_title = :st, version = version + 1
                WHERE id = :id AND version = :v AND status = 'DRAFT'""")
                .param("pay", d.payDate()).param("name", e.name()).param("code", e.code()).param("des", e.designation()).param("dept", e.department())
                .param("et", e.employmentType()).param("jd", e.joiningDate()).param("bank", blank(d.bankName())).param("mode", mode(d.paymentMode()))
                .param("td", d.totalDays()).param("ad", d.absentDays())
                .param("b", m.basicSalary()).param("hr", m.houseRent()).param("cv", m.conveyance()).param("md", m.medical()).param("ot", m.overtime())
                .param("it", m.incomeTax()).param("eo", m.eobi()).param("ar", m.advanceRecovery()).param("abd", m.absentDeduction()).param("od", m.otherDeductions())
                .param("g", m.grossEarnings()).param("t", m.totalDeductions()).param("n", m.netPay())
                .param("pbn", blank(d.preparedByName())).param("pbt", blank(d.preparedByTitle())).param("sn", blank(d.signatoryName())).param("st", blank(d.signatoryTitle()))
                .param("id", id).param("v", version).update());
        audit.record("PAYSLIP_DRAFT_UPDATED", "payslip", id, null, Map.of("month", d.month().toString()));
    }

    void deleteDraft(UUID id) {
        Payslip p = lock(id);
        if (!p.status().equals("DRAFT")) throw ApiException.invalid("PAYSLIP_ISSUED", "Issued payslips are kept for the record and cannot be deleted.");
        jdbc.sql("DELETE FROM payslip WHERE id = :id AND status = 'DRAFT'").param("id", id).update();
        audit.record("PAYSLIP_DRAFT_DELETED", "payslip", id, null, Map.of("month", p.periodMonth().toString()));
    }

    // ---- issue and correct -----------------------------------------------------------------------

    /** Renders and stores the PDF, makes it visible to the employee; a correction supersedes the payslip it replaces. */
    void issue(UUID id, int version) {
        Payslip p = lock(id);
        if (!p.status().equals("DRAFT")) throw ApiException.invalid("PAYSLIP_ISSUED", "This payslip was already issued.");
        if (p.version() != version) throw ApiException.conflict("STALE_VERSION", "Someone else changed this payslip. Reload it and try again.");
        p.figures().requireIssuable();
        if (p.supersedesId() != null) {
            Payslip original = lock(p.supersedesId());
            if (!original.status().equals("ISSUED")) throw ApiException.invalid("PAYSLIP_NOT_CORRECTABLE", "The payslip this corrects is no longer the issued one.");
            jdbc.sql("UPDATE payslip SET status = 'SUPERSEDED', version = version + 1 WHERE id = :id").param("id", original.id()).update();
        }
        byte[] pdf = renderer.payslip(PayslipPdf.sheet(p));
        var stored = files.storeGenerated(PayslipPdf.fileName(p), "application/pdf", pdf, FileCategory.GENERATED_PDF, "payslip", id);
        UUID me = CurrentUsers.require().id();
        jdbc.sql("UPDATE payslip SET status = 'ISSUED', pdf_file_id = :f, issued_at = now(), issued_by = :by, version = version + 1 WHERE id = :id")
                .param("f", stored.id()).param("by", me).param("id", id).update();
        audit.record(p.supersedesId() == null ? "PAYSLIP_ISSUED" : "PAYSLIP_CORRECTION_ISSUED", "payslip", id, null,
                p.supersedesId() == null ? Map.of("employeeId", p.employeeUserId().toString(), "month", p.periodMonth().toString())
                        : Map.of("employeeId", p.employeeUserId().toString(), "month", p.periodMonth().toString(), "supersedes", p.supersedesId().toString()));
        String label = PayslipPdf.monthLabel(p.periodMonth());
        notifications.notify(p.employeeUserId(), "PAYSLIP_ISSUED", p.supersedesId() == null ? "Payslip for " + label : "Corrected payslip for " + label,
                p.supersedesId() == null ? "Your payslip is ready to download." : "A corrected payslip replaces the earlier one.", "/payslips", "payslip", id);
    }

    /** Starts a correction: a new draft with the same figures that will supersede the issued payslip when issued. */
    UUID correct(UUID issuedId, String reason) {
        if (reason == null || reason.isBlank()) throw ApiException.field("reason", "Say what is being corrected.");
        Payslip p = lock(issuedId);
        if (!p.status().equals("ISSUED")) throw ApiException.invalid("PAYSLIP_NOT_ISSUED", "Only an issued payslip can be corrected.");
        if (exists(p.employeeUserId(), p.periodMonth(), "DRAFT")) {
            throw ApiException.invalid("PAYSLIP_DRAFT_EXISTS", "A draft for this employee and month already exists. Finish or delete it first.");
        }
        UUID id = Ids.newId();
        insert(id, new Draft(p.employeeUserId(), YearMonth.from(p.periodMonth()), p.payDate(), p.totalDays(), p.absentDays(), p.bankName(), p.paymentMode(),
                p.figures(), p.preparedByName(), p.preparedByTitle(), p.signatoryName(), p.signatoryTitle()), issuedId, reason.trim());
        audit.record("PAYSLIP_CORRECTION_STARTED", "payslip", id, null, Map.of("supersedes", issuedId.toString(), "month", p.periodMonth().toString()));
        return id;
    }

    // ---- reads -----------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    Payslip get(UUID id) {
        return jdbc.sql(GET_SQL).param("id", id).query(PayrollService::map).optional().orElseThrow(() -> ApiException.notFound("Payslip"));
    }

    @Transactional(readOnly = true)
    List<Payslip> list(UUID employeeId, YearMonth month, String status) {
        return jdbc.sql(LIST_SQL)
                .param("emp", employeeId).param("m", month == null ? null : month.atDay(1)).param("s", status).query(PayrollService::map).list();
    }

    /** The signed-in employee's own payslips: issued and superseded only, never drafts, never anyone else's. */
    @Transactional(readOnly = true)
    List<Payslip> own(UUID me) {
        return jdbc.sql(OWN_SQL)
                .param("me", me).query(PayrollService::map).list();
    }

    // ---- helpers ---------------------------------------------------------------------------------

    /*
     * The read queries, built once. Each clause is joined with an explicit space: a text block's content never starts
     * or ends with whitespace, so "FROM payslip p" + a block starting with WHERE produced "pWHERE" (BadSqlGrammarException).
     * PayrollSqlTest checks these exact strings; PayrollPostgresIT executes them.
     */
    private static final String SELECT =
            "SELECT p.*, (SELECT s.id FROM payslip s WHERE s.supersedes_id = p.id AND s.status = 'ISSUED') AS superseded_by_id FROM payslip p";
    static final String GET_SQL = SELECT + " WHERE p.id = :id";
    static final String LOCK_SQL = SELECT + " WHERE p.id = :id FOR UPDATE OF p";
    static final String LIST_SQL = SELECT
            + " WHERE (CAST(:emp AS uuid) IS NULL OR p.employee_user_id = :emp)"
            + " AND (CAST(:m AS date) IS NULL OR p.period_month = :m)"
            + " AND (CAST(:s AS varchar) IS NULL OR p.status = :s)"
            + " ORDER BY p.period_month DESC, p.employee_name, p.created_at DESC LIMIT 500";
    static final String OWN_SQL = SELECT
            + " WHERE p.employee_user_id = :me AND p.status IN ('ISSUED','SUPERSEDED')"
            + " ORDER BY p.period_month DESC, (p.status = 'SUPERSEDED'), p.issued_at DESC, p.created_at DESC"; // current before replaced, even on equal timestamps

    private Payslip lock(UUID id) {
        return jdbc.sql(LOCK_SQL).param("id", id).query(PayrollService::map).optional()
                .orElseThrow(() -> ApiException.notFound("Payslip"));
    }

    private boolean exists(UUID employee, LocalDate month, String status) {
        return jdbc.sql("SELECT count(*) FROM payslip WHERE employee_user_id = :e AND period_month = :m AND status = :s")
                .param("e", employee).param("m", month).param("s", status).query(Long.class).single() > 0;
    }

    private void insert(UUID id, Draft d, UUID supersedes, String reason) {
        Employee e = employee(d.employeeUserId());
        PayslipFigures m = d.figures();
        jdbc.sql("""
                INSERT INTO payslip (id, employee_user_id, period_month, pay_date, supersedes_id, correction_reason, employee_name, employee_code, designation,
                  department, employment_type, joining_date, bank_name, payment_mode, total_days, absent_days, basic_salary, house_rent, conveyance, medical,
                  overtime, income_tax, eobi, advance_recovery, absent_deduction, other_deductions, gross_earnings, total_deductions, net_pay,
                  prepared_by_name, prepared_by_title, signatory_name, signatory_title, created_by)
                VALUES (:id, :emp, :month, :pay, :sup, :reason, :name, :code, :des, :dept, :et, :jd, :bank, :mode, :td, :ad, :b, :hr, :cv, :md, :ot, :it, :eo,
                  :ar, :abd, :od, :g, :t, :n, :pbn, :pbt, :sn, :st, :by)""")
                .param("id", id).param("emp", d.employeeUserId()).param("month", d.month().atDay(1)).param("pay", d.payDate()).param("sup", supersedes)
                .param("reason", reason).param("name", e.name()).param("code", e.code()).param("des", e.designation()).param("dept", e.department())
                .param("et", e.employmentType()).param("jd", e.joiningDate()).param("bank", blank(d.bankName())).param("mode", mode(d.paymentMode()))
                .param("td", d.totalDays()).param("ad", d.absentDays())
                .param("b", m.basicSalary()).param("hr", m.houseRent()).param("cv", m.conveyance()).param("md", m.medical()).param("ot", m.overtime())
                .param("it", m.incomeTax()).param("eo", m.eobi()).param("ar", m.advanceRecovery()).param("abd", m.absentDeduction()).param("od", m.otherDeductions())
                .param("g", m.grossEarnings()).param("t", m.totalDeductions()).param("n", m.netPay())
                .param("pbn", blank(d.preparedByName())).param("pbt", blank(d.preparedByTitle())).param("sn", blank(d.signatoryName())).param("st", blank(d.signatoryTitle()))
                .param("by", CurrentUsers.require().id()).update();
    }

    private Employee employee(UUID userId) {
        return jdbc.sql("""
                SELECT u.full_name, ep.employee_code, ep.designation, d.name AS department, ep.employment_type, ep.joining_date
                FROM app_user u JOIN employee_profile ep ON ep.user_id = u.id LEFT JOIN department d ON d.id = ep.department_id
                WHERE u.id = :id AND u.role = 'EMPLOYEE'""")
                .param("id", userId)
                .query((rs, n) -> new Employee(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), Db.date(rs, "joining_date")))
                .optional().orElseThrow(() -> ApiException.field("employeeId", "Choose an employee with an employee profile."));
    }

    private static void validate(Draft d) {
        if (d.employeeUserId() == null) throw ApiException.field("employeeId", "Choose the employee.");
        if (d.month() == null) throw ApiException.field("month", "Choose the payroll month.");
        if (d.payDate() == null) throw ApiException.field("payDate", "Enter the payment date.");
        if (d.totalDays() < 1 || d.totalDays() > d.month().lengthOfMonth()) {
            throw ApiException.field("totalDays", "Total days must be between 1 and " + d.month().lengthOfMonth() + ".");
        }
        if (d.absentDays() < 0 || d.absentDays() > d.totalDays()) throw ApiException.field("absentDays", "Absent days must be between 0 and the total days.");
        if (d.figures().netPay().signum() < 0) throw ApiException.field("totalDeductions", "Deductions are larger than the gross earnings.");
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static String mode(String s) { return s == null || s.isBlank() ? "Bank Transfer" : s.trim(); }

    private static Payslip map(ResultSet rs, int n) throws SQLException {
        PayslipFigures m = new PayslipFigures(rs.getBigDecimal("basic_salary"), rs.getBigDecimal("house_rent"), rs.getBigDecimal("conveyance"),
                rs.getBigDecimal("medical"), rs.getBigDecimal("overtime"), rs.getBigDecimal("income_tax"), rs.getBigDecimal("eobi"),
                rs.getBigDecimal("advance_recovery"), rs.getBigDecimal("absent_deduction"), rs.getBigDecimal("other_deductions"));
        return new Payslip(Db.uuid(rs, "id"), Db.uuid(rs, "employee_user_id"), Db.date(rs, "period_month"), Db.date(rs, "pay_date"), rs.getString("status"),
                Db.uuid(rs, "supersedes_id"), rs.getString("correction_reason"), Db.uuid(rs, "superseded_by_id"), rs.getString("employee_name"),
                rs.getString("employee_code"), rs.getString("designation"), rs.getString("department"), rs.getString("employment_type"),
                Db.date(rs, "joining_date"), rs.getString("bank_name"), rs.getString("payment_mode"), rs.getInt("total_days"), rs.getInt("absent_days"), m,
                rs.getString("prepared_by_name"), rs.getString("prepared_by_title"), rs.getString("signatory_name"), rs.getString("signatory_title"),
                Db.uuid(rs, "pdf_file_id"), Db.instant(rs, "issued_at"), rs.getInt("version"), Db.instant(rs, "created_at"));
    }

}
