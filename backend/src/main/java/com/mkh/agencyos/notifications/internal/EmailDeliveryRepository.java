package com.mkh.agencyos.notifications.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface EmailDeliveryRepository extends JpaRepository<EmailDelivery, UUID> {

    boolean existsByIdempotencyKey(String key);

    Page<EmailDelivery> findByStatusIn(List<EmailDelivery.Status> statuses, Pageable pageable);

    /** Recovers emails left in SENDING by a crash. */
    @Modifying
    @Query(value = "UPDATE email_delivery SET status = 'RETRY_SCHEDULED', next_attempt_at = now() WHERE status = 'SENDING' AND updated_at < now() - interval '10 minutes'", nativeQuery = true)
    int releaseStuck();
}
