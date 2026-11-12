package com.mkh.agencyos.payroll.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.documents.DocumentRenderer;
import com.mkh.agencyos.files.FileResponses;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.files.StoredFile;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Payroll API. Everything under /api/v1/payroll needs PAYROLL_MANAGE (Founder only). Employees use
 * /api/v1/me/payslips, which only ever reads the signed-in user's own issued payslips; another person's
 * payslip id answers 404 there, exactly like one that does not exist.
 */
@RestController
class PayrollController {

    record Write(@NotNull UUID employeeId, @NotNull @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])") String month, @NotNull LocalDate payDate,
                 @Min(1) @Max(31) int totalDays, @Min(0) @Max(31) int absentDays, @Size(max = 80) String bankName, @Size(max = 40) String paymentMode,
                 @DecimalMin("0") BigDecimal basicSalary, @DecimalMin("0") BigDecimal houseRent, @DecimalMin("0") BigDecimal conveyance,
                 @DecimalMin("0") BigDecimal medical, @DecimalMin("0") BigDecimal overtime, @DecimalMin("0") BigDecimal incomeTax,
                 @DecimalMin("0") BigDecimal eobi, @DecimalMin("0") BigDecimal advanceRecovery, @DecimalMin("0") BigDecimal absentDeduction,
                 @DecimalMin("0") BigDecimal otherDeductions, @Size(max = 120) String preparedByName, @Size(max = 120) String preparedByTitle,
                 @Size(max = 120) String signatoryName, @Size(max = 120) String signatoryTitle, int version) { }
    record VersionRequest(int version) { }
    record CorrectionRequest(@NotBlank @Size(max = 500) String reason) { }
    record IdResponse(UUID id) { }
    record EmployeeOption(UUID id, String name, String code, String designation) { }

    record Row(UUID id, UUID employeeId, String employeeName, String employeeCode, String designation, String department, String employmentType,
               LocalDate joiningDate, String month, LocalDate payDate, String status, UUID supersedesId, UUID supersededById, String correctionReason,
               int totalDays, int absentDays, int paidDays, String bankName, String paymentMode,
               BigDecimal basicSalary, BigDecimal houseRent, BigDecimal conveyance, BigDecimal medical, BigDecimal overtime,
               BigDecimal incomeTax, BigDecimal eobi, BigDecimal advanceRecovery, BigDecimal absentDeduction, BigDecimal otherDeductions,
               BigDecimal grossEarnings, BigDecimal totalDeductions, BigDecimal netPay, String preparedByName, String preparedByTitle,
               String signatoryName, String signatoryTitle, boolean hasPdf, Instant issuedAt, int version) { }

    /** What an employee sees in their own list. */
    record OwnRow(UUID id, String month, LocalDate payDate, String status, boolean corrected, boolean replaced,
                  BigDecimal grossEarnings, BigDecimal totalDeductions, BigDecimal netPay, Instant issuedAt) { }

    private final PayrollService payroll;
    private final DocumentRenderer renderer;
    private final FileStore files;
    private final JdbcClient jdbc;

    PayrollController(PayrollService payroll, DocumentRenderer renderer, FileStore files, JdbcClient jdbc) {
        this.payroll = payroll; this.renderer = renderer; this.files = files; this.jdbc = jdbc;
    }

    // ---- Founder: payroll management --------------------------------------------------------------

    @GetMapping("/api/v1/payroll/payslips")
    @PreAuthorize(Perm.HAS + Perm.PAYROLL_MANAGE + Perm.END)
    List<Row> list(@RequestParam(required = false) UUID employeeId, @RequestParam(required = false) String month,
                   @RequestParam(required = false) String status) {
        if (status != null && !List.of("DRAFT", "ISSUED", "SUPERSEDED").contains(status)) throw ApiException.field("status", "Unknown status.");
        return payroll.list(employeeId, month == null || month.isBlank() ? null : yearMonth(month), status).stream().map(PayrollController::row).toList();
    }

    @GetMapping("/api/v1/payroll/payslips/{id}")
    @PreAuthorize(Perm.HAS + Perm.PAYROLL_MANAGE + Perm.END)
    Row get(@PathVariable UUID id) { return row(payroll.get(id)); }

    @GetMapping("/api/v1/payroll/employees")
    @PreAuthorize(Perm.HAS + Perm.PAYROLL_MANAGE + Perm.END)
    List<EmployeeOption> employees() {
        return jdbc.sql("""
                SELECT u.id, u.full_name, ep.employee_code, ep.designation FROM app_user u JOIN employee_profile ep ON ep.user_id = u.id
                WHERE u.role = 'EMPLOYEE' AND u.status <> 'DEACTIVATED' ORDER BY u.full_name""")
                .query((rs, n) -> new EmployeeOption(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4))).list();
    }

    @PostMapping("/api/v1/payroll/payslips")
    @PreAuthorize(Perm.HAS + Perm.PAYROLL_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    IdResponse create(@Valid @RequestBody Write b) { return new IdResponse(payroll.create(draft(b))); }

    @PutMapping("/api/v1/payroll/payslips/{id}")
    @PreAuthorize(Perm.HAS + Perm.PAYROLL_MANAGE + Perm.END)
    void update(@PathVariable UUID id, @Valid @RequestBody Write b) { payroll.update(id, b.version(), draft(b)); }

    @DeleteMapping("/api/v1/payroll/payslips/{id}")
    @PreAuthorize(Perm.HAS + Perm.PAYROLL_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) { payroll.deleteDraft(id); }

    @PostMapping("/api/v1/payroll/payslips/{id}/issue")
    @PreAuthorize(Perm.HAS + Perm.PAYROLL_MANAGE + Perm.END)
    void issue(@PathVariable UUID id, @RequestBody VersionRequest b) { payroll.issue(id, b.version()); }

    @PostMapping("/api/v1/payroll/payslips/{id}/corrections")
    @PreAuthorize(Perm.HAS + Perm.PAYROLL_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    IdResponse correct(@PathVariable UUID id, @Valid @RequestBody CorrectionRequest b) { return new IdResponse(payroll.correct(id, b.reason())); }

    /** Issued: the stored PDF (what the employee received). Draft: a preview rendered now. */
    @GetMapping("/api/v1/payroll/payslips/{id}/pdf")
    @PreAuthorize(Perm.HAS + Perm.PAYROLL_MANAGE + Perm.END)
    @Transactional(readOnly = true)
    ResponseEntity<?> pdf(@PathVariable UUID id) {
        PayrollService.Payslip p = payroll.get(id);
        if (p.pdfFileId() != null) return stored(p);
        return FileResponses.bytes("Payslip-draft-preview.pdf", "application/pdf", renderer.payslip(PayslipPdf.sheet(p)));
    }

    // ---- Employee: own payslips --------------------------------------------------------------------

    @GetMapping("/api/v1/me/payslips")
    @PreAuthorize(Perm.HAS + Perm.PAYSLIP_VIEW_OWN + Perm.END)
    List<OwnRow> own() {
        return payroll.own(CurrentUsers.require().id()).stream().map(p -> new OwnRow(p.id(), p.periodMonth().toString().substring(0, 7), p.payDate(),
                p.status(), p.supersedesId() != null, p.status().equals("SUPERSEDED"), p.figures().grossEarnings(), p.figures().totalDeductions(),
                p.figures().netPay(), p.issuedAt())).toList();
    }

    @GetMapping("/api/v1/me/payslips/{id}/pdf")
    @PreAuthorize(Perm.HAS + Perm.PAYSLIP_VIEW_OWN + Perm.END)
    @Transactional(readOnly = true)
    ResponseEntity<?> ownPdf(@PathVariable UUID id) {
        UUID me = CurrentUsers.require().id();
        PayrollService.Payslip p = payroll.own(me).stream().filter(x -> x.id().equals(id)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Payslip")); // someone else's payslip is indistinguishable from a missing one
        return stored(p);
    }

    // ---- helpers ----------------------------------------------------------------------------------

    private ResponseEntity<?> stored(PayrollService.Payslip p) {
        StoredFile f = files.find(p.pdfFileId()).orElseThrow(() -> ApiException.notFound("PDF"));
        return FileResponses.attachment(f, files.open(f.id()));
    }

    private static PayrollService.Draft draft(Write b) {
        return new PayrollService.Draft(b.employeeId(), yearMonth(b.month()), b.payDate(), b.totalDays(), b.absentDays(), b.bankName(), b.paymentMode(),
                new PayslipFigures(b.basicSalary(), b.houseRent(), b.conveyance(), b.medical(), b.overtime(), b.incomeTax(), b.eobi(), b.advanceRecovery(),
                        b.absentDeduction(), b.otherDeductions()),
                b.preparedByName(), b.preparedByTitle(), b.signatoryName(), b.signatoryTitle());
    }

    private static YearMonth yearMonth(String s) {
        try {
            return YearMonth.parse(s);
        } catch (java.time.format.DateTimeParseException e) {
            throw ApiException.field("month", "Use the format YYYY-MM.");
        }
    }

    private static Row row(PayrollService.Payslip p) {
        PayslipFigures m = p.figures();
        return new Row(p.id(), p.employeeUserId(), p.employeeName(), p.employeeCode(), p.designation(), p.department(), p.employmentType(), p.joiningDate(),
                p.periodMonth().toString().substring(0, 7), p.payDate(), p.status(), p.supersedesId(), p.supersededById(), p.correctionReason(),
                p.totalDays(), p.absentDays(), p.totalDays() - p.absentDays(), p.bankName(), p.paymentMode(),
                m.basicSalary(), m.houseRent(), m.conveyance(), m.medical(), m.overtime(), m.incomeTax(), m.eobi(), m.advanceRecovery(), m.absentDeduction(),
                m.otherDeductions(), m.grossEarnings(), m.totalDeductions(), m.netPay(), p.preparedByName(), p.preparedByTitle(), p.signatoryName(),
                p.signatoryTitle(), p.pdfFileId() != null, p.issuedAt(), p.version());
    }
}
