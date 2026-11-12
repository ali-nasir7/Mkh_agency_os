package com.mkh.agencyos.arch;

import com.mkh.agencyos.AgencyOsApplication;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/** Spring Modulith: modules only use each other's public API packages, and there are no dependency cycles (docs/01). */
class ModularityTest {

    @Test
    void moduleBoundariesHold() {
        ApplicationModules.of(AgencyOsApplication.class).verify();
    }
}
