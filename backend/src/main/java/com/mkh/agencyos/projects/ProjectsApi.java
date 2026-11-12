package com.mkh.agencyos.projects;

import com.mkh.agencyos.common.security.CurrentUser;
import java.util.Optional;
import java.util.UUID;

/** Project access rules shared with tasks and files (docs/05 §4, P-12). */
public interface ProjectsApi {

    record ProjectRef(UUID id, String code, String name, UUID clientId, String status, UUID projectManagerId) { }

    Optional<ProjectRef> find(UUID projectId);

    /** All projects for PROJECT_MANAGE_ALL; members otherwise. */
    boolean canView(UUID projectId, CurrentUser user);

    /** PROJECT_MANAGE_ALL, or MANAGER on this project (P-12). */
    boolean canManage(UUID projectId, CurrentUser user);

    boolean isMember(UUID projectId, UUID userId);

    /** Creates a project for a client (used by quotation conversion when requested). */
    UUID create(NewProject project);

    record NewProject(UUID clientId, UUID serviceId, String name, String description, UUID projectManagerId, java.time.LocalDate startDate,
                      java.time.LocalDate expectedDeliveryDate, java.math.BigDecimal budget, String budgetCurrency, UUID sourceQuotationId) { }
}
