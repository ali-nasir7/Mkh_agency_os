package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.users.AccessLevel;
import com.mkh.agencyos.users.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "known_device")
public class KnownDevice {
    @Id private UUID id = Ids.newId();
    @Column(name = "user_id", nullable = false) private UUID userId;
    @Column(name = "device_hash", nullable = false, columnDefinition = "char(64)") private String deviceHash;
    @Column(name = "first_seen_at", nullable = false) private Instant firstSeenAt = Instant.now();
    @Column(name = "last_seen_at", nullable = false) private Instant lastSeenAt = Instant.now();

    protected KnownDevice() { }
    public KnownDevice(UUID userId, String deviceHash) { this.userId = userId; this.deviceHash = deviceHash; }
    public void seen(Instant now) { lastSeenAt = now; }
}
