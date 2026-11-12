package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.users.Role;
import com.mkh.agencyos.users.UserDirectory;
import com.mkh.agencyos.users.UserStatus;
import com.mkh.agencyos.users.UserSummary;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class UserDirectoryService implements UserDirectory {

    private static final Duration CACHE_TTL = Duration.ofSeconds(60);

    private record Cached(int version, UserStatus status, Set<String> permissions, Instant loadedAt) { }

    private final AppUserRepository users;
    private final Map<UUID, Cached> cache = new ConcurrentHashMap<>();

    public UserDirectoryService(AppUserRepository users) { this.users = users; }

    @Override
    public Optional<UserSummary> find(UUID id) { return users.findById(id).map(AppUser::summary); }

    @Override
    public Map<UUID, UserSummary> findAll(Collection<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        return users.findAllByIdIn(ids).stream().map(AppUser::summary).collect(Collectors.toMap(UserSummary::id, Function.identity()));
    }

    @Override
    public UserSummary requireActiveEmployee(UUID id) {
        UserSummary u = find(id).orElseThrow(() -> ApiException.field("assigneeId", "This person was not found."));
        if (u.role() == Role.GROWTH_PARTNER) throw ApiException.field("assigneeId", "Growth Partners cannot be assigned internal work.");
        if (!u.isActive()) throw ApiException.field("assigneeId", "This account is not active.");
        return u;
    }

    /** Loaded server-side per request and cached for at most 60 s; evicted on every access change (docs/05 §4). */
    @Override
    public Set<String> permissionsOf(UUID userId) {
        Cached c = cache.get(userId);
        if (c != null && c.loadedAt().plus(CACHE_TTL).isAfter(Instant.now())) {
            return c.status() == UserStatus.ACTIVE ? c.permissions() : Set.of();
        }
        AppUser u = users.findById(userId).orElse(null);
        if (u == null) return Set.of();
        Set<String> perms = Set.copyOf(users.permissionCodes(u.profileKey(), u.getId()));
        cache.put(userId, new Cached(u.getPermissionsVersion(), u.getStatus(), perms, Instant.now()));
        return u.getStatus() == UserStatus.ACTIVE ? perms : Set.of();
    }

    public boolean isActive(UUID userId) {
        permissionsOf(userId);
        Cached c = cache.get(userId);
        return c != null && c.status() == UserStatus.ACTIVE;
    }

    public void evict(UUID userId) { cache.remove(userId); }

    @Override
    public Optional<UserSummary> founder() { return users.findFirstByRole(Role.FOUNDER).map(AppUser::summary); }
}
