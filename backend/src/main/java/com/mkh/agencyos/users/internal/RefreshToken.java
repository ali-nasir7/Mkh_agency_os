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
@Table(name = "refresh_token")
public class RefreshToken {
    @Id private UUID id = Ids.newId();
    @Column(name = "user_id", nullable = false) private UUID userId;
    @Column(name = "family_id", nullable = false) private UUID familyId;
    @Column(name = "token_hash", nullable = false, columnDefinition = "char(64)") private String tokenHash;
    @Column(name = "issued_at", nullable = false) private Instant issuedAt;
    @Column(name = "expires_at", nullable = false) private Instant expiresAt;
    @Column(name = "last_used_at") private Instant lastUsedAt;
    @Column(name = "revoked_at") private Instant revokedAt;
    @Column(name = "revoke_reason") private String revokeReason;
    @Column(name = "replaced_by_id") private UUID replacedById;
    @Column(name = "user_agent") private String userAgent;
    @Column(name = "ip_hash", columnDefinition = "char(64)") private String ipHash;

    protected RefreshToken() { }

    public RefreshToken(UUID userId, UUID familyId, String tokenHash, Instant now, Instant expiresAt, String userAgent, String ipHash) {
        this.userId = userId; this.familyId = familyId; this.tokenHash = tokenHash; this.issuedAt = now; this.lastUsedAt = now;
        this.expiresAt = expiresAt; this.userAgent = userAgent == null ? null : userAgent.substring(0, Math.min(300, userAgent.length()));
        this.ipHash = ipHash;
    }

    public boolean usable(Instant now) { return revokedAt == null && expiresAt.isAfter(now); }
    public void revoke(Instant now, String reason) { if (revokedAt == null) { revokedAt = now; revokeReason = reason; } }
    public void rotatedTo(UUID next, Instant now) { replacedById = next; revoke(now, "ROTATED"); }
    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getFamilyId() { return familyId; }
    public Instant getIssuedAt() { return issuedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getLastUsedAt() { return lastUsedAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public String getRevokeReason() { return revokeReason; }
    public String getUserAgent() { return userAgent; }
}
