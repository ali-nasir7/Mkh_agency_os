package com.mkh.agencyos.users;

import java.util.UUID;

/** Account lifecycle operations used by the employees and growthpartners modules. */
public interface AccountAdministration {

    record NewAccount(String email, String fullName, Role role, AccessLevel accessLevel) { }

    /** Creates an INVITED account and emails a single-use setup link. Returns the new user id. */
    UUID invite(NewAccount account, UUID invitedBy);

    /** Re-sends a setup link (the previous link stops working). */
    void reinvite(UUID userId, UUID actor);

    void suspend(UUID userId, UUID actor, String reason);

    void reactivate(UUID userId, UUID actor);

    void changeAccessLevel(UUID userId, AccessLevel level, UUID actor);

    void updateName(UUID userId, String fullName, String phone);

    /** Replaces an employee's individual permission grants (Founder-only permissions are refused). */
    void setGrants(UUID userId, java.util.Set<String> permissionCodes, UUID actor);
}
