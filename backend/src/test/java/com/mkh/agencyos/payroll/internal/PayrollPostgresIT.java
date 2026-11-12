package com.mkh.agencyos.payroll.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.documents.DocumentRenderer;
import com.mkh.agencyos.files.FileCategory;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.files.StoredFile;
import com.mkh.agencyos.notifications.InAppNotifications;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The real PayrollService and PayrollController on real PostgreSQL: every read query (the "pWHERE" regression), each
 * list filter alone and combined, draft -> update -> issue -> get -> own list -> PDF download -> correction -> supersede,
 * ordering, and employee isolation.
 *
 * <p>Non-destructive by construction: everything runs in ONE transaction on one connection that is always rolled back,
 * including the test's own employees and, if the database predates it, the V14 schema itself. A database without any
 * schema (CI) is migrated first.
 *
 * <pre>PAYROLL_IT_DB_URL=jdbc:postgresql://localhost:5432/mkh_it PAYROLL_IT_DB_USER=.. PAYROLL_IT_DB_PASSWORD=.. mvn test -Dtest=PayrollPostgresIT</pre>
 */
@EnabledIfEnvironmentVariable(named = "PAYROLL_IT_DB_URL", matches = "jdbc:postgresql:.+")
class PayrollPostgresIT {

    /** Stores generated PDFs in memory but writes a genuine uploaded_file row, so payslip.pdf_file_id keeps its real FK. */
    static final class RowBackedFileStore implements FileStore {
        final JdbcClient jdbc;
        final Map<UUID, byte[]> bytes = new ConcurrentHashMap<>();
        final Map<UUID, StoredFile> meta = new ConcurrentHashMap<>();
        RowBackedFileStore(JdbcClient jdbc) { this.jdbc = jdbc; }

        @Override public StoredFile storeGenerated(String filename, String contentType, byte[] b, FileCategory category, String ownerType, UUID ownerId) {
            UUID id = UUID.randomUUID();
            String sha;
            try { sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); } catch (Exception e) { throw new IllegalStateException(e); }
            jdbc.sql("""
                    INSERT INTO uploaded_file (id, storage_key, original_filename, content_type, size_bytes, sha256, category, owner_entity_type, owner_entity_id)
                    VALUES (:id, :key, :name, :type, :size, :sha, :cat, :ot, :oid)""")
                    .param("id", id).param("key", "it/" + id).param("name", filename).param("type", contentType).param("size", (long) b.length)
                    .param("sha", sha).param("cat", category.name()).param("ot", ownerType).param("oid", ownerId).update();
            bytes.put(id, b);
            StoredFile f = new StoredFile(id, filename, contentType, b.length, category, ownerType, ownerId, null, java.time.Instant.now(), false);
            meta.put(id, f);
            return f;
        }
        @Override public Optional<StoredFile> find(UUID id) { return Optional.ofNullable(meta.get(id)); }
        @Override public InputStream open(UUID id) { return new ByteArrayInputStream(bytes.get(id)); }
        @Override public StoredFile store(Upload upload) { throw new UnsupportedOperationException(); }
        @Override public List<StoredFile> forOwner(String t, UUID id) { return List.of(); }
        @Override public void delete(UUID id) { throw new UnsupportedOperationException(); }
        @Override public void setClientVisible(UUID id, boolean visible) { throw new UnsupportedOperationException(); }
        @Override public Set<String> allowedTypes(FileCategory category) { return Set.of("application/pdf"); }
    }

    record World(JdbcClient jdbc, PayrollService service, PayrollController controller, RowBackedFileStore files, UUID founder, UUID alice, UUID bob) { }

    @AfterEach
    void clear() { SecurityContextHolder.clearContext(); }

    private static void signIn(UUID id, String profile, String... perms) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "HS256").subject(id.toString()).claim(CurrentUsers.PROFILE_CLAIM, profile).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, java.util.Arrays.stream(perms).map(SimpleGrantedAuthority::new).toList(), id.toString()));
    }

    /** Runs {@code body} in a transaction that is always rolled back. */
    private static void inRolledBackTransaction(java.util.function.Consumer<World> body) {
        SingleConnectionDataSource ds = new SingleConnectionDataSource(System.getenv("PAYROLL_IT_DB_URL"),
                System.getenv().getOrDefault("PAYROLL_IT_DB_USER", "mkh"), System.getenv().getOrDefault("PAYROLL_IT_DB_PASSWORD", "mkh_dev_only"), true);
        try {
            JdbcClient jdbc = JdbcClient.create(ds);
            boolean empty = jdbc.sql("SELECT count(*) FROM information_schema.tables WHERE table_name = 'flyway_schema_history'").query(Long.class).single() == 0;
            if (empty) Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate(); // throwaway CI database only
            TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
            tx.executeWithoutResult(status -> {
                status.setRollbackOnly();
                boolean hasPayroll = jdbc.sql("SELECT count(*) FROM information_schema.tables WHERE table_name = 'payslip'").query(Long.class).single() > 0;
                if (!hasPayroll) jdbc.sql(read("/db/migration/V14__payroll.sql")).update(); // schema exists only inside this transaction
                UUID founder = jdbc.sql("SELECT id FROM app_user WHERE role = 'FOUNDER'").query(UUID.class).optional().orElseGet(() -> user(jdbc, "FOUNDER", null));
                UUID alice = employee(jdbc, "Alice Payroll-IT", "ITA");
                UUID bob = employee(jdbc, "Bob Payroll-IT", "ITB");
                RowBackedFileStore files = new RowBackedFileStore(jdbc);
                PayrollService service = new PayrollService(jdbc, new DocumentRenderer(), files, mock(AuditTrail.class), mock(InAppNotifications.class));
                body.accept(new World(jdbc, service, new PayrollController(service, new DocumentRenderer(), files, jdbc), files, founder, alice, bob));
            });
        } finally {
            ds.destroy();
        }
    }

    private static String read(String path) {
        try (InputStream in = PayrollPostgresIT.class.getResourceAsStream(path)) { return new String(in.readAllBytes(), StandardCharsets.UTF_8); }
        catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }

    private static UUID user(JdbcClient jdbc, String role, String level) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_user (id, email, full_name, role, access_level, status) VALUES (:id, :e, :n, :r, :l, 'INVITED')")
                .param("id", id).param("e", "payroll-it-" + id + "@example.test").param("n", "IT " + role).param("r", role).param("l", level).update();
        return id;
    }

    private static UUID employee(JdbcClient jdbc, String name, String codeSuffix) {
        UUID id = user(jdbc, "EMPLOYEE", "STANDARD");
        jdbc.sql("UPDATE app_user SET full_name = :n WHERE id = :id").param("n", name).param("id", id).update();
        jdbc.sql("INSERT INTO employee_profile (user_id, employee_code, designation, joining_date) VALUES (:id, :c, 'Graphic Designer', DATE '2025-03-01')")
                .param("id", id).param("c", "IT-" + codeSuffix + "-" + id.toString().substring(0, 6)).update();
        return id;
    }

    static BigDecimal d(String v) { return new BigDecimal(v); }

    /** Keeps the downloaded PDFs in target/fidelity for visual inspection. */
    private static void save(String name, byte[] pdf) {
        try {
            java.nio.file.Path dir = java.nio.file.Path.of("target", "fidelity");
            java.nio.file.Files.createDirectories(dir);
            java.nio.file.Files.write(dir.resolve(name), pdf);
        } catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }

    private static PayrollService.Draft draft(UUID emp, String month, PayslipFigures f) {
        YearMonth ym = YearMonth.parse(month);
        return new PayrollService.Draft(emp, ym, ym.atEndOfMonth(), ym.lengthOfMonth(), 0, "HBL", "Bank Transfer", f,
                "Alina Fatima", "HR / Administration", "Muhammad Kashan Hamid", "Founder, MKH Digital Solution Pvt-Ltd");
    }

    private static String pdfText(byte[] pdf) {
        try (PDDocument d = Loader.loadPDF(pdf)) {
            assertThat(d.getNumberOfPages()).isEqualTo(1);
            return new PDFTextStripper().getText(d);
        } catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }

    @SuppressWarnings("unchecked")
    private static byte[] body(ResponseEntity<?> r) {
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        try (InputStream in = ((ResponseEntity<InputStreamResource>) r).getBody().getInputStream()) { return in.readAllBytes(); }
        catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }

    @Test
    void fullPayrollFlowOnPostgres() {
        inRolledBackTransaction(w -> {
            PayrollService s = w.service();
            signIn(w.founder(), "FOUNDER", "PAYROLL_MANAGE");

            // ---- create drafts: Alice Oct (reference figures), Alice Nov, Bob Oct
            UUID aliceOct = s.create(draft(w.alice(), "2026-10", PayslipTest.reference()));
            UUID aliceNov = s.create(draft(w.alice(), "2026-11", new PayslipFigures(d("60000"), null, null, null, null, d("500"), null, null, null, null)));
            UUID bobOct = s.create(draft(w.bob(), "2026-10", new PayslipFigures(d("40000"), d("10000"), null, null, null, null, d("370"), null, null, null)));
            PayrollService.Payslip a = s.get(aliceOct);
            assertThat(a.status()).isEqualTo("DRAFT");
            assertThat(a.figures().grossEarnings()).isEqualByComparingTo("80000");
            assertThat(a.figures().totalDeductions()).isEqualByComparingTo("1370");
            assertThat(a.figures().netPay()).isEqualByComparingTo("78630");
            assertThat(a.employeeName()).isEqualTo("Alice Payroll-IT"); // snapshot from the profile
            assertThat(w.jdbc().sql("SELECT gross_earnings, total_deductions, net_pay, paid_days FROM payslip WHERE id = :id").param("id", aliceOct)
                    .query((rs, n) -> List.of(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getBigDecimal(3), BigDecimal.valueOf(rs.getInt(4)))).single())
                    .usingElementComparator(BigDecimal::compareTo).containsExactly(d("80000"), d("1370"), d("78630"), d("31"));

            // ---- list: every filter alone and combined (only this test's rows are counted)
            Set<UUID> mine = Set.of(aliceOct, aliceNov, bobOct);
            java.util.function.Function<List<PayrollService.Payslip>, List<UUID>> ours = l -> l.stream().map(PayrollService.Payslip::id).filter(mine::contains).toList();
            assertThat(ours.apply(s.list(null, null, null))).containsExactlyInAnyOrder(aliceOct, aliceNov, bobOct);
            assertThat(ours.apply(s.list(w.alice(), null, null))).containsExactlyInAnyOrder(aliceOct, aliceNov);
            assertThat(ours.apply(s.list(null, YearMonth.of(2026, 10), null))).containsExactlyInAnyOrder(aliceOct, bobOct);
            assertThat(ours.apply(s.list(null, null, "DRAFT"))).containsExactlyInAnyOrder(aliceOct, aliceNov, bobOct);
            assertThat(ours.apply(s.list(null, null, "ISSUED"))).isEmpty();
            assertThat(ours.apply(s.list(w.alice(), YearMonth.of(2026, 10), null))).containsExactly(aliceOct);
            assertThat(ours.apply(s.list(w.bob(), YearMonth.of(2026, 10), "DRAFT"))).containsExactly(bobOct);
            assertThat(ours.apply(s.list(w.bob(), YearMonth.of(2026, 11), null))).isEmpty();
            // ordering: month DESC, then employee name
            assertThat(ours.apply(s.list(null, null, null))).containsExactly(aliceNov, aliceOct, bobOct);

            // ---- update a draft (optimistic version), totals recomputed
            s.update(aliceNov, s.get(aliceNov).version(), draft(w.alice(), "2026-11",
                    new PayslipFigures(d("60000"), d("15000"), null, null, null, d("500"), null, null, null, null)));
            assertThat(s.get(aliceNov).figures().netPay()).isEqualByComparingTo("74500");
            assertThatThrownBy(() -> s.create(draft(w.alice(), "2026-10", PayslipTest.reference())))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("PAYSLIP_DRAFT_EXISTS"));

            // ---- issue Alice Oct: stored PDF, status, visible to Alice only
            s.issue(aliceOct, s.get(aliceOct).version());
            PayrollService.Payslip issued = s.get(aliceOct);
            assertThat(issued.status()).isEqualTo("ISSUED");
            assertThat(issued.pdfFileId()).isNotNull();
            assertThat(issued.issuedAt()).isNotNull();
            assertThat(ours.apply(s.list(null, null, "ISSUED"))).containsExactly(aliceOct);
            assertThatThrownBy(() -> s.update(aliceOct, issued.version(), draft(w.alice(), "2026-10", PayslipTest.reference())))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("PAYSLIP_ISSUED"));

            // ---- PDF: Founder download (stored file) and the real content
            byte[] founderPdf = body(w.controller().pdf(aliceOct));
            save("payslip-it-issued.pdf", founderPdf);
            String text = pdfText(founderPdf);
            for (String e : List.of("October 2026", "Alice Payroll-IT", "Graphic Designer", "50,000", "20,000", "80,000", "1,370", "PKR 78,630",
                    "Rupees Seventy-Eight Thousand Six Hundred Thirty Only", "31-Oct-2026", "HBL")) {
                assertThat(text).as("issued PDF text").contains(e);
            }
            assertThat(w.jdbc().sql("SELECT size_bytes FROM uploaded_file WHERE id = :id").param("id", issued.pdfFileId()).query(Long.class).single())
                    .isEqualTo((long) founderPdf.length);
            // draft preview renders too
            assertThat(pdfText(FileResponsesBody.of(w.controller().pdf(bobOct)))).contains("Bob Payroll-IT", "PKR 49,630");

            // ---- employee view: Alice sees hers; Bob sees nothing and cannot fetch Alice's
            signIn(w.alice(), "EMPLOYEE_STANDARD", "PAYSLIP_VIEW_OWN");
            assertThat(w.controller().own()).extracting(PayrollController.OwnRow::id).containsExactly(aliceOct);
            assertThat(body(w.controller().ownPdf(aliceOct))).isEqualTo(founderPdf);
            signIn(w.bob(), "EMPLOYEE_STANDARD", "PAYSLIP_VIEW_OWN");
            assertThat(w.controller().own()).isEmpty(); // Bob's payslip is still a draft
            assertThatThrownBy(() -> w.controller().ownPdf(aliceOct))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND));

            // ---- correction: new draft supersedes the issued one when issued
            signIn(w.founder(), "FOUNDER", "PAYROLL_MANAGE");
            UUID correction = s.correct(aliceOct, "House rent was 22,000");
            s.update(correction, s.get(correction).version(), draft(w.alice(), "2026-10",
                    new PayslipFigures(d("50000"), d("22000"), d("5000"), d("5000"), null, d("1000"), d("370"), null, null, null)));
            assertThat(s.get(aliceOct).supersededById()).isNull(); // not superseded until the correction is issued
            s.issue(correction, s.get(correction).version());
            PayrollService.Payslip original = s.get(aliceOct);
            PayrollService.Payslip fixed = s.get(correction);
            assertThat(original.status()).isEqualTo("SUPERSEDED");
            assertThat(original.supersededById()).isEqualTo(correction); // superseded lookup
            assertThat(fixed.status()).isEqualTo("ISSUED");
            assertThat(fixed.supersedesId()).isEqualTo(aliceOct);
            assertThat(fixed.figures().netPay()).isEqualByComparingTo("80630");
            byte[] correctedPdf = body(w.controller().pdf(correction));
            save("payslip-it-corrected.pdf", correctedPdf);
            assertThat(pdfText(correctedPdf)).contains("22,000", "PKR 80,630");
            assertThat(ours.apply(s.list(w.alice(), YearMonth.of(2026, 10), "SUPERSEDED"))).containsExactly(aliceOct);
            assertThatThrownBy(() -> s.correct(aliceOct, "again"))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("PAYSLIP_NOT_ISSUED"));

            // ---- Alice's own list: both, newest issue first; the replaced one flagged
            signIn(w.alice(), "EMPLOYEE_STANDARD", "PAYSLIP_VIEW_OWN");
            List<PayrollController.OwnRow> own = w.controller().own();
            assertThat(own).extracting(PayrollController.OwnRow::id).containsExactly(correction, aliceOct);
            assertThat(own.get(0).corrected()).isTrue();
            assertThat(own.get(1).replaced()).isTrue();

            // ---- drafts can be deleted, issued payslips cannot
            signIn(w.founder(), "FOUNDER", "PAYROLL_MANAGE");
            s.deleteDraft(bobOct);
            assertThat(ours.apply(s.list(w.bob(), null, null))).isEmpty();
            assertThatThrownBy(() -> s.deleteDraft(correction)).isInstanceOf(ApiException.class);
        });
    }

    /** Body of a draft-preview response (byte[]). */
    static final class FileResponsesBody {
        static byte[] of(ResponseEntity<?> r) {
            assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
            return (byte[]) r.getBody();
        }
    }

    @Test
    void everythingWasRolledBack() {
        // run a flow, then prove nothing persisted
        UUID[] alice = new UUID[1];
        inRolledBackTransaction(w -> {
            signIn(w.founder(), "FOUNDER", "PAYROLL_MANAGE");
            alice[0] = w.alice();
            w.service().create(draft(w.alice(), "2026-10", PayslipTest.reference()));
        });
        SingleConnectionDataSource ds = new SingleConnectionDataSource(System.getenv("PAYROLL_IT_DB_URL"),
                System.getenv().getOrDefault("PAYROLL_IT_DB_USER", "mkh"), System.getenv().getOrDefault("PAYROLL_IT_DB_PASSWORD", "mkh_dev_only"), true);
        try {
            JdbcClient jdbc = JdbcClient.create(ds);
            assertThat(jdbc.sql("SELECT count(*) FROM app_user WHERE id = :id").param("id", alice[0]).query(Long.class).single()).isZero();
            assertThat(jdbc.sql("SELECT count(*) FROM app_user WHERE email LIKE 'payroll-it-%'").query(Long.class).single()).isZero();
        } finally {
            ds.destroy();
        }
    }
}
