package com.mkh.agencyos.billing.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Daily billing jobs, Karachi time (A-06). Idempotent: a second run on the same day changes nothing. */
@Component
class BillingJobs {

    private static final Logger log = LoggerFactory.getLogger(BillingJobs.class);

    private final InvoiceService invoices;

    BillingJobs(InvoiceService invoices) { this.invoices = invoices; }

    @Scheduled(cron = "0 15 6 * * *", zone = "Asia/Karachi")
    void overdue() {
        int n = invoices.markOverdue();
        if (n > 0) log.info("Marked {} invoice(s) overdue", n);
    }
}
