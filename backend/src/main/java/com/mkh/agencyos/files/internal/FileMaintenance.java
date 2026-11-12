package com.mkh.agencyos.files.internal;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Nightly purge of files deleted more than 30 days ago (not proofs, receipts or generated PDFs), and of
 * receipts uploaded but never attached to an expense within 2 days (abandoned forms; not business records).
 */
@Component
class FileMaintenance {
    private static final Logger log = LoggerFactory.getLogger(FileMaintenance.class);
    private final JdbcClient jdbc;
    private final LocalFileStore store;

    FileMaintenance(JdbcClient jdbc, LocalFileStore store) { this.jdbc = jdbc; this.store = store; }

    @Scheduled(cron = "0 0 3 * * *", zone = "Asia/Karachi")
    void purge() {
        List<String> keys = jdbc.sql("""
                SELECT storage_key FROM uploaded_file WHERE deleted_at < now() - interval '30 days'
                AND category NOT IN ('PAYMENT_PROOF','EXPENSE_RECEIPT','GENERATED_PDF') AND storage_key NOT LIKE 'purged:%'""")
                .query(String.class).list();
        for (String key : keys) {
            try {
                Files.deleteIfExists(store.resolve(key));
                jdbc.sql("UPDATE uploaded_file SET storage_key = 'purged:' || storage_key WHERE storage_key = :k").param("k", key).update();
            } catch (IOException e) {
                log.warn("Could not purge a deleted file: {}", e.getClass().getSimpleName());
            }
        }
        List<String> abandoned = jdbc.sql("""
                UPDATE uploaded_file f SET deleted_at = now() WHERE f.category = 'EXPENSE_RECEIPT' AND f.owner_entity_id IS NULL AND f.deleted_at IS NULL
                  AND f.created_at < now() - interval '2 days' AND NOT EXISTS (SELECT 1 FROM expense e WHERE e.receipt_file_id = f.id)
                RETURNING f.storage_key""").query(String.class).list();
        for (String key : abandoned) {
            try {
                Files.deleteIfExists(store.resolve(key));
                jdbc.sql("UPDATE uploaded_file SET storage_key = 'purged:' || storage_key WHERE storage_key = :k").param("k", key).update();
            } catch (IOException e) {
                log.warn("Could not purge an abandoned receipt: {}", e.getClass().getSimpleName());
            }
        }
    }
}
