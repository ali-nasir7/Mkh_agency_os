package com.mkh.agencyos.growthpartners;

import java.util.UUID;

/**
 * The client a signed-in Growth Partner account belongs to (C-33). Every portal query is scoped by this id, so a
 * portal account can never read another client's (another Growth Partner's) data. The id comes from the caller's own
 * growth_partner_profile row, never from the request.
 */
public interface PortalScope {

    /** The caller's client id; 403 when the caller is not an active Growth Partner account. */
    UUID requireClientId();
}
