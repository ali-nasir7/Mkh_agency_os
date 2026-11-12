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
@Table(name = "otp_challenge")
public class OtpChallenge {
    public static final int MAX_ATTEMPTS = 5;
    @Id private UUID id = Ids.newId();
    @Column(name = "user_id", nullable = false) private UUID userId;
    @Column(nullable = false) private String purpose;
    @Column(name = "code_hash", nullable = false, columnDefinition = "char(64)") private String codeHash;
    @Column(name = "expires_at", nullable = false) private Instant expiresAt;
    @Column(nullable = false) private int attempts;
    @Column(name = "consumed_at") private Instant consumedAt;
    @Column(name = "created_at", nullable = false) private Instant createdAt = Instant.now();

    protected OtpChallenge() { }
    public OtpChallenge(UUID userId, String purpose, String codeHash, Instant expiresAt) { this.userId = userId; this.purpose = purpose; this.codeHash = codeHash; this.expiresAt = expiresAt; }
    public boolean usable(Instant now) { return consumedAt == null && attempts < MAX_ATTEMPTS && expiresAt.isAfter(now); }
    public void failedAttempt() { attempts++; }
    public void consume(Instant now) { consumedAt = now; }
    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getCodeHash() { return codeHash; }
}
