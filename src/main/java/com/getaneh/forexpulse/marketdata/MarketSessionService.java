
package com.getaneh.forexpulse.marketdata;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class MarketSessionService {

    public enum SessionStatus {
        OPEN,
        CLOSED,
        DAILY_BREAK,
        HOLIDAY
    }

    public static final ZoneId MARKET_ZONE =
            ZoneId.of("America/New_York");

    private static final LocalTime DAILY_CLOSE =
            LocalTime.of(17, 0);

    private static final LocalTime DAILY_REOPEN =
            LocalTime.of(18, 0);

    private static final int SESSION_LOOKBACK_MINUTES =
            8 * 24 * 60;

    private final Set<LocalDate> holidays;

    public MarketSessionService(
            @Value("${forexpulse.market.holidays:}") String configuredHolidays) {

        this.holidays = parseHolidays(configuredHolidays);
    }

    public SessionStatus getSessionStatus(Instant instant) {

        if (instant == null) {
            throw new IllegalArgumentException(
                    "Market session instant cannot be null.");
        }

        ZonedDateTime marketTime =
                instant.atZone(MARKET_ZONE);

        LocalDate date = marketTime.toLocalDate();
        LocalTime time = marketTime.toLocalTime();
        DayOfWeek day = marketTime.getDayOfWeek();

        if (holidays.contains(date)) {
            return SessionStatus.HOLIDAY;
        }

        if (day == DayOfWeek.SATURDAY) {
            return SessionStatus.CLOSED;
        }

        if (day == DayOfWeek.SUNDAY) {
            return time.isBefore(DAILY_REOPEN)
                    ? SessionStatus.CLOSED
                    : SessionStatus.OPEN;
        }

        if (day == DayOfWeek.FRIDAY) {
            return time.isBefore(DAILY_CLOSE)
                    ? SessionStatus.OPEN
                    : SessionStatus.CLOSED;
        }

        if (day == DayOfWeek.MONDAY
                || day == DayOfWeek.TUESDAY
                || day == DayOfWeek.WEDNESDAY
                || day == DayOfWeek.THURSDAY) {

            if (!time.isBefore(DAILY_CLOSE)
                    && time.isBefore(DAILY_REOPEN)) {
                return SessionStatus.DAILY_BREAK;
            }

            return SessionStatus.OPEN;
        }

        return SessionStatus.CLOSED;
    }

    public boolean isMarketOpenAt(Instant instant) {
        return getSessionStatus(instant) == SessionStatus.OPEN;
    }

    public SessionStatus getCurrentSessionStatus() {
        return getSessionStatus(Instant.now());
    }

    /**
     * Finds the actual opening instant of the current continuous
     * OPEN session.
     *
     * Returns empty when the supplied instant is not inside an
     * OPEN session.
     *
     * Uses the market calendar rather than application startup time.
     */
    public Optional<Instant> findSessionOpenedAt(Instant instant) {

        if (instant == null) {
            throw new IllegalArgumentException(
                    "Session lookup instant cannot be null.");
        }

        if (!isMarketOpenAt(instant)) {
            return Optional.empty();
        }

        Instant currentMinute =
                instant.truncatedTo(ChronoUnit.MINUTES);

        for (int offset = 0;
             offset <= SESSION_LOOKBACK_MINUTES;
             offset++) {

            Instant candidate =
                    currentMinute.minus(offset, ChronoUnit.MINUTES);

            if (!isMarketOpenAt(candidate)) {
                continue;
            }

            Instant previousMinute =
                    candidate.minus(1, ChronoUnit.MINUTES);

            if (!isMarketOpenAt(previousMinute)) {
                return Optional.of(candidate);
            }
        }

        throw new IllegalStateException(
                "Could not determine the opening time of the current "
                        + "market session within the supported lookback.");
    }

    public Optional<Instant> findCurrentSessionOpenedAt() {
        return findSessionOpenedAt(Instant.now());
    }

    private Set<LocalDate> parseHolidays(String configuredHolidays) {

        if (configuredHolidays == null
                || configuredHolidays.isBlank()) {
            return Set.of();
        }

        try {
            return Arrays.stream(configuredHolidays.split(","))
                    .map(String::trim)
                    .filter(value -> !value.isEmpty())
                    .map(LocalDate::parse)
                    .collect(Collectors.toUnmodifiableSet());

        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(
                    "Invalid ForexPulse market holiday configuration. "
                            + "Use comma-separated ISO dates: yyyy-MM-dd.",
                    exception
            );
        }
    }
}
