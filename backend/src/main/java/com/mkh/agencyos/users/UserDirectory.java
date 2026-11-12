package com.mkh.agencyos.users;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Read access to accounts for other modules. */
public interface UserDirectory {
    Optional<UserSummary> find(UUID id);
    Map<UUID, UserSummary> findAll(Collection<UUID> ids);
    /** Throws a 422 if the id is not an active employee (assignment targets). */
    UserSummary requireActiveEmployee(UUID id);
    Set<String> permissionsOf(UUID userId);
    Optional<UserSummary> founder();
}
