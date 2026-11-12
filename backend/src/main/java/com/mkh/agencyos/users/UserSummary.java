package com.mkh.agencyos.users;

import java.util.UUID;

/** Public view of an account for other modules. */
public record UserSummary(UUID id, String email, String fullName, Role role, AccessLevel accessLevel, UserStatus status) {

    public String profileKey() {
        return switch (role) {
            case FOUNDER -> "FOUNDER";
            case GROWTH_PARTNER -> "GROWTH_PARTNER";
            case EMPLOYEE -> accessLevel == AccessLevel.EXECUTIVE ? "EMPLOYEE_EXECUTIVE" : "EMPLOYEE_STANDARD";
        };
    }

    public boolean isActive() { return status == UserStatus.ACTIVE; }
}
