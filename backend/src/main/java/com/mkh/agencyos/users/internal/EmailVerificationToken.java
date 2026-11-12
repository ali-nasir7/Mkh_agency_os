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
@Table(name = "email_verification_token")
public class EmailVerificationToken {
    @Id private UUID id = Ids.newId();
    @Column(name = "user_id", nullable = false) private UUID userId;
    @Column(nullable = false, columnDefinition = "citext") private String email;
    @Column(name = "token_hash", nullable = false, columnDefinition = "char(64)") private String tokenHash;
    @Column(name = "expires_at", nullable = false) private Instant expiresAt;
    @Column(name = "used_at") private Instant usedAt;
    @Column(name = "created_at", nullable = false) private Instant createdAt = Instant.now();

    protected EmailVerificationToken() { }
    public EmailVerificationToken(UUID userId, String email, String tokenHash, Instant expiresAt) { this.userId = userId; this.email = email; this.tokenHash = tokenHash; this.expiresAt = expiresAt; }
    public boolean usable(Instant now) { return usedAt == null && expiresAt.isAfter(now); }
    public void use(Instant now) { usedAt = now; }
    public UUID getUserId() { return userId; }
    public String getEmail() { return email; }
}
