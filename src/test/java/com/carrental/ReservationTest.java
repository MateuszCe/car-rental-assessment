package com.carrental;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit tests for the half-open "active at an instant" rule, the single most
 * important piece of domain logic. Hours are used (not just dates) because the
 * exercise asks for a "date and time".
 */
class ReservationTest {

    private static final LocalDateTime DAY1_10H = LocalDateTime.of(2026, 1, 1, 10, 0);

    private static Reservation reservation(LocalDateTime start, LocalDateTime end) {
        return new Reservation(1, CarType.SEDAN, start, end);
    }

    private static LocalDateTime at(int day, int hour) {
        return LocalDateTime.of(2026, 1, day, hour, 0);
    }

    /**
     * The half-open rule, probed instant by instant against the fixed
     * reservation [day1 10:00, day3 10:00). The expected column doubles as a
     * readable spec: active from pickup up to, but not including, return.
     */
    @ParameterizedTest(name = "active at [d{0} {1}h) against [d1 10h..d3 10h) => {2}")
    @CsvSource({
            // day, hour, expectedActive
            "1, 9,  false", // one hour before pickup
            "1, 10, true",  // exactly at pickup -> active (lower bound is inclusive)
            "2, 0,  true",  // mid-rental
            "3, 9,  true",  // one hour before return
            "3, 10, false", // exactly at return -> already freed (upper bound is exclusive)
            "3, 11, false", // after return
    })
    void isActiveFollowsHalfOpenRule(int day, int hour, boolean expected) {
        Reservation reservation = reservation(DAY1_10H, at(3, 10));

        assertEquals(expected, reservation.isActiveAt(at(day, hour)));
    }

    @Test
    void rejectsEndNotAfterStart() {
        assertThrows(IllegalArgumentException.class,
                () -> reservation(DAY1_10H, DAY1_10H));
    }
}
