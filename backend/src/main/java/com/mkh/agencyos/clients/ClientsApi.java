package com.mkh.agencyos.clients;

import java.util.Optional;
import java.util.UUID;

/** Client creation and lookup for other modules (lead conversion, quotations, billing). */
public interface ClientsApi {

    record NewClient(String name, String company, String email, String phone, String country, String defaultCurrency,
                     UUID sourceLeadId) { }

    record ClientRef(UUID id, String clientCode, String name, String company, String email, String defaultCurrency,
                     String addressLine1, String addressLine2, String city, String country, String taxNumber) {
        /** First line on documents: company if present, otherwise the person (reference invoice "ISSUED TO"). */
        public String documentLine1() { return company != null && !company.isBlank() ? company : name; }
        public String documentLine2() { return company != null && !company.isBlank() ? name : null; }
    }

    UUID create(NewClient client);

    Optional<ClientRef> find(UUID id);

    Optional<UUID> findBySourceLead(UUID leadId);
}
