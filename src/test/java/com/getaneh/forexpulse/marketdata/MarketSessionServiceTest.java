
package com.getaneh.forexpulse.marketdata;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketSessionServiceTest {

    private static final ZoneId NEW_YORK =
            ZoneId.of("America/New_York");

    private final MarketSessionService service =
            new MarketSessionService("");

    private Instant newYorkTime(
            int year,
            int month,
            int day,
            int hour,
            int minute) {

        return LocalDate.of(year, month, day)
                .atTime(LocalTime.of(hour, minute))
                .atZone(NEW_YORK)
                .toInstant();
    }

    @Test
    void saturdayMustBeClosed() {
        assertEquals(
                MarketSessionService.SessionStatus.CLOSED,
                service.getSessionStatus(
                        newYorkTime(2026, 12, 19, 12, 0))
        );
    }

    @Test
    void sundayBeforeReopeningMustBeClosed() {
        assertEquals(
                MarketSessionService.SessionStatus.CLOSED,
                service.getSessionStatus(
                        newYorkTime(2026, 12, 20, 17, 59))
        );
    }

    @Test
    void sundayAtReopeningMustBeOpen() {
        assertEquals(
                MarketSessionService.SessionStatus.OPEN,
                service.getSessionStatus(
                        newYorkTime(2026, 12, 20, 18, 0))
        );
    }

    @Test
    void weekdayDailyBreakMustBeDetected() {
        assertEquals(
                MarketSessionService.SessionStatus.DAILY_BREAK,
                service.getSessionStatus(
                        newYorkTime(2026, 12, 21, 17, 30))
        );
    }

    @Test
    void weekdayAfterDailyBreakMustBeOpen() {
        assertEquals(
                MarketSessionService.SessionStatus.OPEN,
                service.getSessionStatus(
                        newYorkTime(2026, 12, 21, 18, 0))
        );
    }

    @Test
    void fridayAtCloseMustBeClosed() {
        assertEquals(
                MarketSessionService.SessionStatus.CLOSED,
                service.getSessionStatus(
                        newYorkTime(2026, 12, 18, 17, 0))
        );
    }

    @Test
    void fridayBeforeCloseMustBeOpen() {
        assertEquals(
                MarketSessionService.SessionStatus.OPEN,
                service.getSessionStatus(
                        newYorkTime(2026, 12, 18, 16, 59))
        );
    }

    @Test
    void configuredHolidayMustBeDetected() {
        MarketSessionService holidayService =
                new MarketSessionService("2026-12-25");

        assertEquals(
                MarketSessionService.SessionStatus.HOLIDAY,
                holidayService.getSessionStatus(
                        newYorkTime(2026, 12, 25, 12, 0))
        );
    }

    @Test
    void daylightSavingMustBeHandledAutomatically() {
        assertTrue(service.isMarketOpenAt(
                newYorkTime(2026, 7, 5, 18, 0)));

        assertTrue(service.isMarketOpenAt(
                newYorkTime(2026, 1, 4, 18, 0)));
    }

    @Test
    void dailyBreakMustNotBeReportedAsOpen() {
        assertFalse(service.isMarketOpenAt(
                newYorkTime(2026, 12, 21, 17, 30)));
    }
    @Test
void sundayReopeningMustReturnActualSessionOpeningTime() {
    Instant expected = newYorkTime(2026, 12, 20, 18, 0);
    Instant current = newYorkTime(2026, 12, 20, 18, 15);

    assertEquals(
            expected,
            service.findSessionOpenedAt(current).orElseThrow()
    );
}

@Test
void weekdayReopeningAfterDailyBreakMustReturnSixPm() {
    Instant expected = newYorkTime(2026, 12, 21, 18, 0);
    Instant current = newYorkTime(2026, 12, 21, 18, 10);

    assertEquals(
            expected,
            service.findSessionOpenedAt(current).orElseThrow()
    );
}

@Test
void closedMarketMustNotHaveCurrentSessionOpeningTime() {
    Instant closedTime = newYorkTime(2026, 12, 20, 17, 30);

    assertTrue(
            service.findSessionOpenedAt(closedTime).isEmpty()
    );
}

@Test
void holidayMustNotBeTreatedAsAnOpenSession() {
    MarketSessionService holidayService =
            new MarketSessionService("2026-12-21");

    Instant holidayTime = newYorkTime(2026, 12, 21, 12, 0);

    assertTrue(
            holidayService.findSessionOpenedAt(holidayTime).isEmpty()
    );
}
}
