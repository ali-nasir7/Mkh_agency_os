package com.mkh.agencyos.users.internal;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KnownDeviceRepository extends JpaRepository<KnownDevice, UUID> {
    Optional<KnownDevice> findByUserIdAndDeviceHash(UUID userId, String deviceHash);
}
