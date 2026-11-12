package com.mkh.agencyos.common.time;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import org.springframework.stereotype.Component;

/** Business dates are Karachi dates (A-02). Inject this instead of calling now() so tests can fix time. */
@Component
public class BusinessClock {

    public static final ZoneId ZONE = ZoneId.of("Asia/Karachi");
    private final Clock clock;

    public BusinessClock(Clock clock) { this.clock = clock; }

    public Instant now() { return clock.instant(); }
    public LocalDate today() { return LocalDate.now(clock.withZone(ZONE)); }
    public YearMonth thisMonth() { return YearMonth.now(clock.withZone(ZONE)); }
}
