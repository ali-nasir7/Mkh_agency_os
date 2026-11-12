package com.mkh.agencyos.catalog.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.Perm;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/** Service catalogue (MP §6.H). Prices live here, never in the frontend. */
@RestController
@RequestMapping("/api/v1/catalog")
class CatalogController {

    record CategoryDto(UUID id, @NotBlank @Size(max = 80) String name, @Pattern(regexp = "monitor|code|target|pen|play|layers|zap|cpu") String iconKey,
                       int sortOrder, boolean active) { }
    record PackageDto(UUID id, UUID serviceId, @NotBlank @Size(max = 120) String name, @Size(max = 4000) String description, List<@Size(max = 200) String> features,
                      @NotNull @DecimalMin("0") BigDecimal price, @NotNull @Pattern(regexp = "PKR|USD|CAD|AED") String currency,
                      @NotNull @Pattern(regexp = "ONE_TIME|MONTHLY") String billingType, @Min(1) Integer durationValue,
                      @Pattern(regexp = "DAYS|WEEKS|MONTHS") String durationUnit, int sortOrder, boolean active, int version) { }
    record ServiceDto(UUID id, @NotNull UUID categoryId, String categoryName, @NotBlank @Size(max = 120) String name, @Size(max = 4000) String description,
                      @NotNull @Pattern(regexp = "ONE_TIME|MONTHLY_RETAINER|CUSTOM_QUOTE") String pricingModel, @DecimalMin("0") BigDecimal basePrice,
                      @Pattern(regexp = "PKR|USD|CAD|AED") String currency, @DecimalMin("0") @DecimalMax("100") BigDecimal defaultTaxRate,
                      boolean active, int sortOrder, int version, List<PackageDto> packages) { }

    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final ObjectMapper json;

    CatalogController(JdbcClient jdbc, AuditTrail audit, ObjectMapper json) { this.jdbc = jdbc; this.audit = audit; this.json = json; }

    @GetMapping("/categories")
    @PreAuthorize(Perm.HAS + Perm.WORK_VIEW_OWN + Perm.END)
    List<CategoryDto> categories() {
        return jdbc.sql("SELECT id, name, icon_key, sort_order, active FROM service_category ORDER BY sort_order, name")
                .query((rs, n) -> new CategoryDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getBoolean(5))).list();
    }

    @PostMapping("/categories")
    @PreAuthorize(Perm.HAS + Perm.CATALOG_MANAGE + Perm.END)
    @Transactional
    CategoryDto saveCategory(@Valid @RequestBody CategoryDto b) {
        UUID id = b.id() == null ? Ids.newId() : b.id();
        jdbc.sql("""
                INSERT INTO service_category (id, name, icon_key, sort_order, active) VALUES (:id, :name, :icon, :sort, :active)
                ON CONFLICT (id) DO UPDATE SET name = EXCLUDED.name, icon_key = EXCLUDED.icon_key, sort_order = EXCLUDED.sort_order, active = EXCLUDED.active""")
                .param("id", id).param("name", b.name().trim()).param("icon", b.iconKey() == null ? "monitor" : b.iconKey()).param("sort", b.sortOrder())
                .param("active", b.active()).update();
        return categories().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    /** Internal users only; Growth Partner (client) accounts never see the catalogue or its prices. */
    @GetMapping("/services")
    List<ServiceDto> services(@RequestParam(defaultValue = "false") boolean activeOnly) {
        var me = com.mkh.agencyos.common.security.CurrentUsers.require();
        boolean internal = me.can(Perm.WORK_VIEW_OWN);
        if (!internal) throw ApiException.forbidden();
        List<ServiceDto> services = jdbc.sql("""
                SELECT s.*, c.name AS category_name FROM service s JOIN service_category c ON c.id = s.category_id
                WHERE (:all OR s.active) ORDER BY c.sort_order, s.sort_order, s.name""").param("all", !activeOnly && internal)
                .query((rs, n) -> new ServiceDto(Db.uuid(rs, "id"), Db.uuid(rs, "category_id"), rs.getString("category_name"), rs.getString("name"),
                        rs.getString("description"), rs.getString("pricing_model"), internal ? rs.getBigDecimal("base_price") : null,
                        internal ? rs.getString("currency") : null, internal ? rs.getBigDecimal("default_tax_rate") : null, rs.getBoolean("active"),
                        rs.getInt("sort_order"), rs.getInt("version"), new ArrayList<>())).list();
        if (internal && !services.isEmpty()) {
            Map<UUID, List<PackageDto>> pkgs = packages().stream().collect(Collectors.groupingBy(PackageDto::serviceId));
            services = services.stream().map(s -> new ServiceDto(s.id(), s.categoryId(), s.categoryName(), s.name(), s.description(), s.pricingModel(),
                    s.basePrice(), s.currency(), s.defaultTaxRate(), s.active(), s.sortOrder(), s.version(), pkgs.getOrDefault(s.id(), List.of()))).toList();
        }
        return services;
    }

    @PostMapping("/services")
    @PreAuthorize(Perm.HAS + Perm.CATALOG_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    ServiceDto createService(@Valid @RequestBody ServiceDto b) {
        validatePrice(b);
        UUID id = Ids.newId();
        jdbc.sql("""
                INSERT INTO service (id, category_id, name, description, pricing_model, base_price, currency, default_tax_rate, active, sort_order)
                VALUES (:id, :cat, :name, :desc, :model, :price, :cur, :tax, :active, :sort)""")
                .param("id", id).param("cat", b.categoryId()).param("name", b.name().trim()).param("desc", b.description()).param("model", b.pricingModel())
                .param("price", b.basePrice()).param("cur", b.currency()).param("tax", b.defaultTaxRate()).param("active", b.active()).param("sort", b.sortOrder()).update();
        audit.record("SERVICE_CREATED", "service", id, null, Map.of("name", b.name()));
        return one(id);
    }

    @PutMapping("/services/{id}")
    @PreAuthorize(Perm.HAS + Perm.CATALOG_MANAGE + Perm.END)
    @Transactional
    ServiceDto updateService(@PathVariable UUID id, @Valid @RequestBody ServiceDto b) {
        validatePrice(b);
        Db.requireUpdated(jdbc.sql("""
                UPDATE service SET category_id = :cat, name = :name, description = :desc, pricing_model = :model, base_price = :price, currency = :cur,
                  default_tax_rate = :tax, active = :active, sort_order = :sort, version = version + 1 WHERE id = :id AND version = :v""")
                .param("cat", b.categoryId()).param("name", b.name().trim()).param("desc", b.description()).param("model", b.pricingModel())
                .param("price", b.basePrice()).param("cur", b.currency()).param("tax", b.defaultTaxRate()).param("active", b.active())
                .param("sort", b.sortOrder()).param("id", id).param("v", b.version()).update());
        audit.record("SERVICE_UPDATED", "service", id, null, Map.of("name", b.name(), "basePrice", String.valueOf(b.basePrice())));
        return one(id);
    }

    @PostMapping("/services/{serviceId}/packages")
    @PreAuthorize(Perm.HAS + Perm.CATALOG_MANAGE + Perm.END)
    @Transactional
    PackageDto savePackage(@PathVariable UUID serviceId, @Valid @RequestBody PackageDto b) {
        String features = json.writeValueAsString(b.features() == null ? List.of() : b.features());
        if (b.id() == null) {
            UUID id = Ids.newId();
            jdbc.sql("""
                    INSERT INTO service_package (id, service_id, name, description, features, price, currency, billing_type, duration_value, duration_unit, sort_order, active)
                    VALUES (:id, :s, :name, :desc, CAST(:f AS jsonb), :price, :cur, :bt, :dv, :du, :sort, :active)""")
                    .param("id", id).param("s", serviceId).param("name", b.name().trim()).param("desc", b.description()).param("f", features)
                    .param("price", b.price()).param("cur", b.currency()).param("bt", b.billingType()).param("dv", b.durationValue())
                    .param("du", b.durationUnit()).param("sort", b.sortOrder()).param("active", b.active()).update();
            return packages().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
        }
        Db.requireUpdated(jdbc.sql("""
                UPDATE service_package SET name = :name, description = :desc, features = CAST(:f AS jsonb), price = :price, currency = :cur, billing_type = :bt,
                  duration_value = :dv, duration_unit = :du, sort_order = :sort, active = :active, version = version + 1
                WHERE id = :id AND service_id = :s AND version = :v""")
                .param("name", b.name().trim()).param("desc", b.description()).param("f", features).param("price", b.price()).param("cur", b.currency())
                .param("bt", b.billingType()).param("dv", b.durationValue()).param("du", b.durationUnit()).param("sort", b.sortOrder())
                .param("active", b.active()).param("id", b.id()).param("s", serviceId).param("v", b.version()).update());
        return packages().stream().filter(p -> p.id().equals(b.id())).findFirst().orElseThrow();
    }

    private List<PackageDto> packages() {
        return jdbc.sql("SELECT *, features::text AS features_json FROM service_package ORDER BY sort_order, name").query((rs, n) -> new PackageDto(
                Db.uuid(rs, "id"), Db.uuid(rs, "service_id"), rs.getString("name"), rs.getString("description"),
                List.of(json.readValue(rs.getString("features_json"), String[].class)), rs.getBigDecimal("price"), rs.getString("currency"),
                rs.getString("billing_type"), Db.integer(rs, "duration_value"), rs.getString("duration_unit"), rs.getInt("sort_order"),
                rs.getBoolean("active"), rs.getInt("version"))).list();
    }

    private ServiceDto one(UUID id) {
        return services(false).stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow(() -> ApiException.notFound("Service"));
    }

    private static void validatePrice(ServiceDto b) {
        if (!b.pricingModel().equals("CUSTOM_QUOTE") && (b.basePrice() == null || b.currency() == null)) {
            throw ApiException.field("basePrice", "Enter a base price and currency, or choose Custom quotation.");
        }
    }
}
