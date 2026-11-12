package com.mkh.agencyos.files.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.files.FileCategory;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.files.StoredFile;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.apache.tika.Tika;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Local-disk storage for V1; the {@link FileStore} interface allows an S3-compatible store later. */
@Service
class LocalFileStore implements FileStore {

    private static final Set<String> DOCS = Set.of("application/pdf", "image/png", "image/jpeg", "image/webp",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "text/csv", "text/plain", "application/zip");
    private static final Set<String> MEDIA = Set.of("video/mp4", "video/quicktime");
    private static final Set<String> PROOFS = Set.of("application/pdf", "image/png", "image/jpeg", "image/webp");
    private static final Set<FileCategory> SOFT_DELETE = Set.of(FileCategory.PAYMENT_PROOF, FileCategory.EXPENSE_RECEIPT, FileCategory.GENERATED_PDF);

    private final JdbcClient jdbc;
    private final AppProperties props;
    private final Path root;
    private final Tika tika = new Tika();

    LocalFileStore(JdbcClient jdbc, AppProperties props) throws IOException {
        this.jdbc = jdbc;
        this.props = props;
        this.root = Path.of(props.files().localRoot()).toAbsolutePath().normalize();
        Files.createDirectories(root);
    }

    @Override
    public Set<String> allowedTypes(FileCategory c) {
        return switch (c) {
            case PAYMENT_PROOF, EXPENSE_RECEIPT -> PROOFS;
            case DELIVERABLE, PROJECT_FILE, TASK_ATTACHMENT -> union(DOCS, MEDIA);
            case LEAD_IMPORT -> Set.of("text/csv", "text/plain");
            case GENERATED_PDF -> Set.of("application/pdf");
            case BRAND_ASSET -> Set.of("image/png", "image/svg+xml", "application/pdf");
            default -> DOCS;
        };
    }

    private long maxBytes(FileCategory c) {
        return switch (c) {
            case DELIVERABLE -> props.files().deliverableMaxBytes();
            case PAYMENT_PROOF, EXPENSE_RECEIPT -> props.files().proofMaxBytes();
            default -> props.files().defaultMaxBytes();
        };
    }

    @Override
    @Transactional
    public StoredFile store(Upload u) {
        String name = cleanName(u.originalFilename());
        UUID id = Ids.newId();
        String key = LocalDate.now() + "/" + id;
        Path target = resolve(key);
        long limit = maxBytes(u.category());
        try {
            Files.createDirectories(target.getParent());
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            long size;
            try (InputStream in = new DigestInputStream(new BufferedInputStream(u.content()), sha); OutputStream out = Files.newOutputStream(target)) {
                size = copyLimited(in, out, limit);
            }
            String type = detect(target, name);
            if (!allowedTypes(u.category()).contains(type)) {
                Files.deleteIfExists(target);
                throw ApiException.invalid("FILE_TYPE_NOT_ALLOWED", "This file type (" + type + ") is not allowed here.");
            }
            return insert(id, key, name, type, size, HexFormat.of().formatHex(sha.digest()), u.category(), u.ownerEntityType(), u.ownerEntityId());
        } catch (ApiException e) {
            throw e;
        } catch (IOException e) {
            deleteQuietly(target);
            throw new UncheckedIOException("File could not be stored", e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    @Transactional
    public StoredFile storeGenerated(String filename, String contentType, byte[] bytes, FileCategory category, String ownerType, UUID ownerId) {
        UUID id = Ids.newId();
        String key = LocalDate.now() + "/" + id;
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            return insert(id, key, cleanName(filename), contentType, bytes.length, sha, category, ownerType, ownerId);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private StoredFile insert(UUID id, String key, String name, String type, long size, String sha, FileCategory c, String ownerType, UUID ownerId) {
        UUID by = CurrentUsers.optional().map(CurrentUser::id).orElse(null);
        jdbc.sql("""
                INSERT INTO uploaded_file (id, storage_key, original_filename, content_type, size_bytes, sha256, category, owner_entity_type, owner_entity_id, uploaded_by)
                VALUES (:id, :key, :name, :type, :size, :sha, :cat, :ot, :oid, :by)""")
                .param("id", id).param("key", key).param("name", name).param("type", type).param("size", size).param("sha", sha)
                .param("cat", c.name()).param("ot", ownerType).param("oid", ownerId).param("by", by).update();
        removeOnRollback(resolve(key));
        return find(id).orElseThrow();
    }

    @Override
    public Optional<StoredFile> find(UUID id) {
        return jdbc.sql("SELECT * FROM uploaded_file WHERE id = :id AND deleted_at IS NULL").param("id", id).query(LocalFileStore::map).optional();
    }

    @Override
    public List<StoredFile> forOwner(String ownerType, UUID ownerId) {
        return jdbc.sql("SELECT * FROM uploaded_file WHERE owner_entity_type = :t AND owner_entity_id = :id AND deleted_at IS NULL ORDER BY created_at DESC")
                .param("t", ownerType).param("id", ownerId).query(LocalFileStore::map).list();
    }

    @Override
    public InputStream open(UUID id) {
        String key = jdbc.sql("SELECT storage_key FROM uploaded_file WHERE id = :id AND deleted_at IS NULL").param("id", id).query(String.class)
                .optional().orElseThrow(() -> ApiException.notFound("File"));
        try {
            return Files.newInputStream(resolve(key));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.GONE, "FILE_MISSING", "The stored file is no longer available.");
        }
    }

    @Override
    @Transactional
    public void setClientVisible(UUID id, boolean visible) {
        find(id).orElseThrow(() -> ApiException.notFound("File"));
        jdbc.sql("UPDATE uploaded_file SET client_visible = :v WHERE id = :id AND deleted_at IS NULL").param("v", visible).param("id", id).update();
    }

    @Override
    @Transactional
    public void delete(UUID id) {
        StoredFile f = find(id).orElseThrow(() -> ApiException.notFound("File"));
        UUID by = CurrentUsers.optional().map(CurrentUser::id).orElse(null);
        jdbc.sql("UPDATE uploaded_file SET deleted_at = now(), deleted_by = :by WHERE id = :id").param("by", by).param("id", id).update();
        // Proofs, receipts and generated PDFs stay on disk for the audit trail; other files are removed by
        // the nightly purge 30 days after deletion (FileMaintenance).
        if (SOFT_DELETE.contains(f.category())) return;
    }

    static StoredFile map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new StoredFile(rs.getObject("id", UUID.class), rs.getString("original_filename"), rs.getString("content_type"), rs.getLong("size_bytes"),
                FileCategory.valueOf(rs.getString("category")), rs.getString("owner_entity_type"), rs.getObject("owner_entity_id", UUID.class),
                rs.getObject("uploaded_by", UUID.class), rs.getTimestamp("created_at").toInstant(), rs.getBoolean("client_visible"));
    }

    Path resolve(String key) {
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root)) throw new IllegalArgumentException("Invalid storage key");
        return p;
    }

    private String detect(Path file, String name) throws IOException {
        org.apache.tika.metadata.Metadata meta = new org.apache.tika.metadata.Metadata();
        meta.set(org.apache.tika.metadata.TikaCoreProperties.RESOURCE_NAME_KEY, name);
        String type;
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
            type = tika.getDetector().detect(in, meta).getBaseType().toString();
        }
        if ("text/plain".equals(type) && name.toLowerCase(java.util.Locale.ROOT).endsWith(".csv")) return "text/csv";
        if (type.startsWith("text/csv")) return "text/csv";
        return type;
    }

    private static long copyLimited(InputStream in, OutputStream out, long limit) throws IOException {
        byte[] buf = new byte[64 * 1024];
        long total = 0;
        int r;
        while ((r = in.read(buf)) != -1) {
            total += r;
            if (total > limit) throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE", "The file is larger than " + (limit / 1024 / 1024) + " MB.");
            out.write(buf, 0, r);
        }
        return total;
    }

    private static String cleanName(String name) {
        String n = name == null ? "file" : Path.of(name.replace('\\', '/')).getFileName().toString();
        n = n.replaceAll("[\\r\\n\\t\"<>|:*?]", "_");
        return n.length() > 200 ? n.substring(n.length() - 200) : n;
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        java.util.HashSet<String> s = new java.util.HashSet<>(a);
        s.addAll(b);
        return Set.copyOf(s);
    }

    /** The metadata row disappears on rollback; the bytes must too, or they become unreachable orphans. */
    private static void removeOnRollback(Path p) {
        if (!org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) return;
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        if (status == STATUS_ROLLED_BACK) deleteQuietly(p);
                    }
                });
    }

    private static void deleteQuietly(Path p) {
        try { Files.deleteIfExists(p); } catch (IOException ignored) { /* best effort */ }
    }
}
