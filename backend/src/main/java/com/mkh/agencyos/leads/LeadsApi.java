package com.mkh.agencyos.leads;

import java.util.Optional;
import java.util.UUID;

/** Lead operations other modules need (quotations, A-16). */
public interface LeadsApi {

    record LeadRef(UUID id, String name, String company, String email, String phone, String country, String status,
                   UUID convertedClientId, UUID assignedEmployeeId) { }

    Optional<LeadRef> find(UUID id);

    /** Moves NEW/CONTACTED/QUALIFIED leads to PROPOSAL_SENT when a quotation is sent. */
    void proposalSent(UUID leadId);

    /** Converts the lead to a client if not yet converted and marks it WON; returns the client id. */
    UUID convertAndWin(UUID leadId, String currency);
}
