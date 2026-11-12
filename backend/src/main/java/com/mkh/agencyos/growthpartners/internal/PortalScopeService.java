package com.mkh.agencyos.growthpartners.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.growthpartners.PortalScope;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
class PortalScopeService implements PortalScope {

    private final JdbcClient jdbc;

    PortalScopeService(JdbcClient jdbc) { this.jdbc = jdbc; }

    @Override
    public UUID requireClientId() {
        CurrentUser me = CurrentUsers.require();
        if (!me.isGrowthPartner()) throw ApiException.forbidden();
        return jdbc.sql("""
                SELECT g.client_id FROM growth_partner_profile g JOIN app_user u ON u.id = g.user_id
                WHERE g.user_id = :me AND u.status = 'ACTIVE'""").param("me", me.id()).query(UUID.class).optional()
                .orElseThrow(ApiException::forbidden);
    }
}
