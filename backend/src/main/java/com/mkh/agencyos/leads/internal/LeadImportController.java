package com.mkh.agencyos.leads.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.web.CsvReader;
import com.mkh.agencyos.files.FileCategory;
import com.mkh.agencyos.files.FileStore;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

/**
 * CSV lead import (MP §6.D): upload → validated preview with duplicates → commit. Nothing is imported
 * until the person reviews the preview and commits.
 */
@RestController
@RequestMapping("/api/v1/leads/import")
@PreAuthorize(Perm.HAS + Perm.LEAD_MANAGE_ALL + Perm.END)
class LeadImportController {

    static final List<String> COLUMNS = List.of("name", "company", "email", "phone", "country", "industry", "service", "budget", "currency", "source", "priority", "notes");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final int MAX_ROWS = 5000;

    record RowResult(int rowNumber, Map<String, String> values, String outcome, List<String> messages) { }
    record Preview(UUID batchId, String status, int totalRows, int validRows, int duplicateRows, int errorRows, List<String> columns, List<RowResult> rows) { }

    private final JdbcClient jdbc;
    private final FileStore files;
    private final LeadService leads;
    private final AuditTrail audit;
    private final ObjectMapper json;

    LeadImportController(JdbcClient jdbc, FileStore files, LeadService leads, AuditTrail audit, ObjectMapper json) {
        this.jdbc = jdbc; this.files = files; this.leads = leads; this.audit = audit; this.json = json;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Preview upload(@RequestParam("file") MultipartFile file) throws IOException {
        byte[] bytes = file.getBytes();
        var stored = files.store(new FileStore.Upload(file.getOriginalFilename(), new ByteArrayInputStream(bytes), FileCategory.LEAD_IMPORT, "lead_import", null));
        List<List<String>> table;
        try {
            table = CsvReader.read(new InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8), MAX_ROWS);
        } catch (IllegalArgumentException e) {
            throw ApiException.invalid("CSV_TOO_LARGE", e.getMessage());
        }
        if (table.isEmpty()) throw ApiException.invalid("CSV_EMPTY", "The file has no rows.");
        List<String> header = table.getFirst().stream().map(h -> h.trim().toLowerCase(Locale.ROOT)).toList();
        if (!header.contains("name")) throw ApiException.invalid("CSV_HEADER", "The first row must be a header with at least a 'name' column. Expected columns: " + String.join(", ", COLUMNS));
        Map<String, UUID> services = lookup("SELECT lower(name), id FROM service");
        Map<String, UUID> sources = lookup("SELECT lower(name), id FROM lead_source WHERE active");
        UUID batchId = Ids.newId();
        jdbc.sql("INSERT INTO lead_import_batch (id, file_id, status, created_by) VALUES (:id, :f, 'VALIDATED', :by)")
                .param("id", batchId).param("f", stored.id()).param("by", CurrentUsers.require().id()).update();
        Set<String> seenEmails = new HashSet<>();
        Set<String> seenPhones = new HashSet<>();
        int valid = 0, dup = 0, err = 0;
        for (int i = 1; i < table.size(); i++) {
            Map<String, String> v = new LinkedHashMap<>();
            for (int c = 0; c < header.size(); c++) if (COLUMNS.contains(header.get(c))) v.put(header.get(c), c < table.get(i).size() ? table.get(i).get(c) : "");
            List<String> messages = new ArrayList<>();
            String name = v.getOrDefault("name", "");
            if (name.isBlank()) messages.add("Name is required.");
            if (name.length() > 160) messages.add("Name is longer than 160 characters.");
            String email = v.getOrDefault("email", "");
            if (!email.isBlank() && !EMAIL.matcher(email).matches()) messages.add("Email is not valid.");
            String budget = v.getOrDefault("budget", "");
            if (!budget.isBlank()) {
                try { if (new BigDecimal(budget.replace(",", "")).signum() < 0) messages.add("Budget cannot be negative."); }
                catch (NumberFormatException e) { messages.add("Budget is not a number."); }
            }
            String cur = v.getOrDefault("currency", "").toUpperCase(Locale.ROOT);
            if (!cur.isBlank() && !Set.of("PKR", "USD", "CAD", "AED").contains(cur)) messages.add("Currency must be PKR, USD, CAD or AED.");
            String svc = v.getOrDefault("service", "");
            if (!svc.isBlank() && !services.containsKey(svc.toLowerCase(Locale.ROOT))) messages.add("Service '" + svc + "' is not in the catalogue.");
            String src = v.getOrDefault("source", "");
            if (!src.isBlank() && !sources.containsKey(src.toLowerCase(Locale.ROOT))) messages.add("Source '" + src + "' is not a lead source.");
            String prio = v.getOrDefault("priority", "").toUpperCase(Locale.ROOT);
            if (!prio.isBlank() && !Set.of("LOW", "MEDIUM", "HIGH", "URGENT").contains(prio)) messages.add("Priority must be Low, Medium, High or Urgent.");
            String outcome;
            if (!messages.isEmpty()) { outcome = "INVALID"; err++; }
            else {
                String phoneNorm = LeadService.normalisePhone(v.get("phone"));
                boolean fileDup = (!email.isBlank() && !seenEmails.add(email.toLowerCase(Locale.ROOT))) || (phoneNorm != null && !seenPhones.add(phoneNorm));
                var dbDup = leads.findDuplicates(email, v.get("phone"), v.get("company"), name, null);
                if (fileDup) messages.add("Repeated earlier in this file.");
                dbDup.stream().findFirst().ifPresent(d -> messages.add("Matches existing lead " + d.name() + " (" + d.reason() + ")."));
                if (fileDup || !dbDup.isEmpty()) { outcome = "DUPLICATE"; dup++; } else { outcome = "VALID"; valid++; }
            }
            jdbc.sql("INSERT INTO lead_import_row (id, batch_id, row_number, raw_data, outcome, messages) VALUES (:id, :b, :n, CAST(:raw AS jsonb), :o, CAST(:m AS jsonb))")
                    .param("id", Ids.newId()).param("b", batchId).param("n", i + 1).param("raw", json.writeValueAsString(v)).param("o", outcome)
                    .param("m", json.writeValueAsString(messages)).update();
        }
        jdbc.sql("UPDATE lead_import_batch SET total_rows = :t, duplicate_rows = :d, error_rows = :e WHERE id = :id")
                .param("t", table.size() - 1).param("d", dup).param("e", err).param("id", batchId).update();
        return preview(batchId);
    }

    @GetMapping("/{batchId}")
    Preview preview(@PathVariable UUID batchId) {
        record B(String status, int total, int dup, int err, int imported) { }
        B b = jdbc.sql("SELECT status, total_rows, duplicate_rows, error_rows, imported_rows FROM lead_import_batch WHERE id = :id").param("id", batchId)
                .query((rs, n) -> new B(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5))).optional()
                .orElseThrow(() -> ApiException.notFound("Import"));
        List<RowResult> rows = jdbc.sql("SELECT row_number, raw_data::text, outcome, messages::text FROM lead_import_row WHERE batch_id = :id ORDER BY row_number LIMIT 1000")
                .param("id", batchId).query((rs, n) -> new RowResult(rs.getInt(1), readMap(rs.getString(2)), rs.getString(3),
                        List.of(json.readValue(rs.getString(4), String[].class)))).list();
        return new Preview(batchId, b.status(), b.total(), b.total() - b.dup() - b.err(), b.dup(), b.err(), COLUMNS, rows);
    }

    @PostMapping("/{batchId}/commit")
    @Transactional
    Preview commit(@PathVariable UUID batchId, @RequestParam(defaultValue = "false") boolean includeDuplicates) {
        String status = jdbc.sql("SELECT status FROM lead_import_batch WHERE id = :id FOR UPDATE").param("id", batchId).query(String.class).optional()
                .orElseThrow(() -> ApiException.notFound("Import"));
        if (!status.equals("VALIDATED")) throw ApiException.conflict("IMPORT_DONE", "This import was already committed or discarded.");
        Map<String, UUID> services = lookup("SELECT lower(name), id FROM service");
        Map<String, UUID> sources = lookup("SELECT lower(name), id FROM lead_source WHERE active");
        UUID me = CurrentUsers.require().id();
        record R(UUID id, String raw, String outcome) { }
        List<R> rows = jdbc.sql("SELECT id, raw_data::text, outcome FROM lead_import_row WHERE batch_id = :b AND outcome IN ('VALID','DUPLICATE') ORDER BY row_number")
                .param("b", batchId).query((rs, n) -> new R(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3))).list();
        int imported = 0;
        for (R r : rows) {
            if (r.outcome().equals("DUPLICATE") && !includeDuplicates) {
                jdbc.sql("UPDATE lead_import_row SET outcome = 'SKIPPED' WHERE id = :id").param("id", r.id()).update();
                continue;
            }
            Map<String, String> v = readMap(r.raw());
            UUID id = Ids.newId();
            String budget = v.getOrDefault("budget", "");
            BigDecimal b = budget.isBlank() ? null : new BigDecimal(budget.replace(",", ""));
            String cur = v.getOrDefault("currency", "").isBlank() ? (b == null ? null : "PKR") : v.get("currency").toUpperCase(Locale.ROOT);
            String prio = v.getOrDefault("priority", "").isBlank() ? "MEDIUM" : v.get("priority").toUpperCase(Locale.ROOT);
            jdbc.sql("""
                    INSERT INTO lead (id, name, company, email, phone, phone_normalized, country, industry, required_service_id, estimated_budget, budget_currency,
                      lead_source_id, priority, created_by)
                    VALUES (:id, :name, :company, :email, :phone, :pn, :country, :industry, :svc, :budget, :cur, :src, :prio, :me)""")
                    .param("id", id).param("name", v.get("name").trim()).param("company", LeadService.blank(v.get("company")))
                    .param("email", LeadService.blank(v.get("email"))).param("phone", LeadService.blank(v.get("phone")))
                    .param("pn", LeadService.normalisePhone(v.get("phone"))).param("country", LeadService.blank(v.get("country")))
                    .param("industry", LeadService.blank(v.get("industry"))).param("svc", services.get(lower(v.get("service"))))
                    .param("budget", b).param("cur", cur).param("src", sources.get(lower(v.get("source")))).param("prio", prio).param("me", me).update();
            if (!v.getOrDefault("notes", "").isBlank()) {
                jdbc.sql("INSERT INTO lead_note (id, lead_id, author_id, body) VALUES (:id, :l, :a, :b)").param("id", Ids.newId()).param("l", id).param("a", me)
                        .param("b", v.get("notes").trim()).update();
            }
            leads.history(id, null, "NEW", "Imported from CSV");
            jdbc.sql("UPDATE lead_import_row SET outcome = 'IMPORTED', lead_id = :l WHERE id = :id").param("l", id).param("id", r.id()).update();
            imported++;
        }
        jdbc.sql("UPDATE lead_import_batch SET status = 'COMMITTED', imported_rows = :n, committed_at = now() WHERE id = :id").param("n", imported).param("id", batchId).update();
        audit.record("LEADS_IMPORTED", "lead_import_batch", batchId, null, Map.of("imported", imported));
        return preview(batchId);
    }

    @PostMapping("/{batchId}/discard")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void discard(@PathVariable UUID batchId) {
        jdbc.sql("UPDATE lead_import_batch SET status = 'DISCARDED' WHERE id = :id AND status = 'VALIDATED'").param("id", batchId).update();
    }

    private Map<String, UUID> lookup(String sql) {
        Map<String, UUID> m = new HashMap<>();
        jdbc.sql(sql).query((rs, n) -> m.put(rs.getString(1), rs.getObject(2, UUID.class))).list();
        return m;
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> readMap(String raw) { return json.readValue(raw, LinkedHashMap.class); }

    private static String lower(String s) { return s == null ? null : s.trim().toLowerCase(Locale.ROOT); }
}
