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
@Table(name = "invitation")
public class Invitation {
    @Id private UUID id = Ids.newId();
    @Column(nullable = false, columnDefinition = "citext") private String email;
    @Column(name = "full_name", nullable = false) private String fullName;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Role role;
    @Enumerated(EnumType.STRING) @Column(name = "access_level") private AccessLevel accessLevel;
    private String designation;
    @Column(name = "department_id") private UUID departmentId;
    @Column(name = "token_hash", nullable = false, columnDefinition = "char(64)") private String tokenHash;
    @Column(name = "expires_at", nullable = false) private Instant expiresAt;
    @Column(name = "consumed_at") private Instant consumedAt;
    @Column(name = "revoked_at") private Instant revokedAt;
    @Column(name = "invited_by") private UUID invitedBy;
    @Column(name = "user_id") private UUID userId;
    @Column(name = "created_at", nullable = false) private Instant createdAt = Instant.now();

    protected Invitation() { }

    public Invitation(AppUser user, String tokenHash, Instant expiresAt, UUID invitedBy) {
        this.email = user.getEmail(); this.fullName = user.getFullName(); this.role = user.getRole();
        this.accessLevel = user.getAccessLevel(); this.tokenHash = tokenHash; this.expiresAt = expiresAt;
        this.invitedBy = invitedBy; this.userId = user.getId();
    }

    public boolean open(Instant now) { return consumedAt == null && revokedAt == null && expiresAt.isAfter(now); }
    public void consume(Instant now) { consumedAt = now; }
    public void revoke(Instant now) { if (consumedAt == null && revokedAt == null) revokedAt = now; }
    public UUID getId() { return id; }
    public String getEmail() { return email; }
    public String getFullName() { return fullName; }
    public Role getRole() { return role; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getConsumedAt() { return consumedAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public UUID getUserId() { return userId; }
}
