package com.mkh.agencyos.common.security;

import com.mkh.agencyos.common.error.ApiException;
import java.util.Set;
import java.util.UUID;

/** The authenticated caller, as resolved for this request (permissions loaded server-side, docs/05 §4). */
public record CurrentUser(UUID id, String profile, Set<String> permissions) {

    public boolean can(String permission) { return permissions.contains(permission); }

    public void require(String permission) {
        if (!can(permission)) throw ApiException.forbidden();
    }

    public boolean isFounder() { return "FOUNDER".equals(profile); }
    public boolean isGrowthPartner() { return "GROWTH_PARTNER".equals(profile); }
}
