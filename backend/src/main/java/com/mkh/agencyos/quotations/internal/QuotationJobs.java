package com.mkh.agencyos.quotations.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class QuotationJobs {
    private static final Logger log = LoggerFactory.getLogger(QuotationJobs.class);
    private final QuotationService quotations;

    QuotationJobs(QuotationService quotations) { this.quotations = quotations; }

    @Scheduled(cron = "0 5 0 * * *", zone = "Asia/Karachi")
    void expire() {
        int n = quotations.expire();
        if (n > 0) log.info("Expired {} quotation(s)", n);
    }
}
