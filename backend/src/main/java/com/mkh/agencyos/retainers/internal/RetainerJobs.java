package com.mkh.agencyos.retainers.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Daily retainer jobs, Karachi time. Both are idempotent (unique period constraint, email idempotency keys). */
@Component
class RetainerJobs {

    private static final Logger log = LoggerFactory.getLogger(RetainerJobs.class);
    private final RetainerService retainers;

    RetainerJobs(RetainerService retainers) { this.retainers = retainers; }

    @Scheduled(cron = "0 0 6 * * *", zone = "Asia/Karachi")
    void drafts() {
        int created = 0;
        for (var id : retainers.dueRetainerIds()) {
            // one transaction per period: a failing retainer is logged and does not block the others;
            // a retainer several periods behind (server was down) catches up one period at a time
            for (int guard = 0; guard < 24; guard++) {
                try {
                    var invoice = retainers.generateDraftIfDue(id);
                    if (invoice == null) break;
                    created++;
                } catch (RuntimeException e) {
                    log.error("Retainer {} draft generation failed: {}", id, e.getMessage());
                    break;
                }
            }
        }
        retainers.announceDrafts(created);
        if (created > 0) log.info("Created {} retainer invoice draft(s)", created);
    }

    @Scheduled(cron = "0 30 6 * * *", zone = "Asia/Karachi")
    void renewals() {
        int n = retainers.renewalReminders();
        if (n > 0) log.info("Sent {} retainer renewal reminder(s)", n);
    }
}
