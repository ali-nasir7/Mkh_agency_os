package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.users.Role;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {
    Optional<AppUser> findByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCase(String email);
    Optional<AppUser> findFirstByRole(Role role);
    List<AppUser> findAllByIdIn(Collection<UUID> ids);

    /** Profile permissions plus individual grants (docs/05 §2). */
    @Query(value = """
            SELECT pp.permission_code FROM profile_permission pp WHERE pp.profile_key = :profile
            UNION
            SELECT g.permission_code FROM user_permission_grant g WHERE g.user_id = :userId
            """, nativeQuery = true)
    List<String> permissionCodes(String profile, UUID userId);
}
