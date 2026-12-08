package com.carrental;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that prove the system satisfies the stated requirements:
 *  - a car of a given type can be reserved at a desired date/time for N days;
 *  - there are three car types;
 *  - the number of cars of each type is limited.
 */
class RentalServiceTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 1, 1, 10, 0);

    /** Fixed at START so "start must not be in the past" is deterministic: START counts as "now". */
    private static final Clock CLOCK = Clock.fixed(START.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

    private static RentalService serviceWith(int sedan, int suv, int van) {
        Map<CarType, Integer> capacity = new EnumMap<>(CarType.class);
        capacity.put(CarType.SEDAN, sedan);
        capacity.put(CarType.SUV, suv);
        capacity.put(CarType.VAN, van);
        return new RentalService(capacity, CLOCK);
    }

    // --- Requirement: reserve a car of a given type at a date/time for N days ---

    @Test
    void reservesWhenCarAvailable() {
        RentalService service = serviceWith(1, 1, 1);

        Optional<Reservation> result = service.reserve(CarType.SUV, START, 3);

        assertTrue(result.isPresent());
        Reservation reservation = result.get();
        assertEquals(CarType.SUV, reservation.carType());
        assertEquals(START, reservation.pickupTime());
        assertEquals(START.plusDays(3), reservation.returnTime());
    }

    // --- Requirement: there are three car types, each independently limited ---

    @ParameterizedTest
    @EnumSource(CarType.class)
    void everyTypeCanBeReservedIndependently(CarType type) {
        RentalService service = serviceWith(1, 1, 1);

        assertTrue(service.reserve(type, START, 1).isPresent());
    }

    @Test
    void capacityIsTrackedPerTypeNotShared() {
        RentalService service = serviceWith(1, 1, 1);
        service.reserve(CarType.SEDAN, START, 2); // exhausts sedans only

        // SUV and VAN remain available for the same window.
        assertTrue(service.reserve(CarType.SUV, START, 2).isPresent());
        assertTrue(service.reserve(CarType.VAN, START, 2).isPresent());
        // ...but a second overlapping sedan is refused.
        assertFalse(service.reserve(CarType.SEDAN, START, 2).isPresent());
    }

    // --- Requirement: the number of cars of each type is limited ---

    @Test
    void refusesWhenAllCarsOfTypeAreBookedForOverlappingWindow() {
        RentalService service = serviceWith(2, 0, 0);
        assertTrue(service.reserve(CarType.SEDAN, START, 3).isPresent());
        assertTrue(service.reserve(CarType.SEDAN, START, 3).isPresent());

        // Third overlapping request exceeds the capacity of 2.
        assertFalse(service.reserve(CarType.SEDAN, START, 3).isPresent());
    }

    @Test
    void freesCapacityForNonOverlappingWindow() {
        RentalService service = serviceWith(1, 0, 0);
        service.reserve(CarType.SEDAN, START, 2); // [day1 .. day3)

        // Starts exactly when the first ends: back-to-back, no overlap.
        Optional<Reservation> backToBack = service.reserve(CarType.SEDAN, START.plusDays(2), 2);

        assertTrue(backToBack.isPresent());
    }

    @Test
    void capacityConsidersOnlyOverlappingReservations() {
        RentalService service = serviceWith(1, 0, 0);
        // Fill day1..day2, then day3..day4 — neither overlaps the middle gap.
        service.reserve(CarType.SEDAN, START, 1);
        service.reserve(CarType.SEDAN, START.plusDays(2), 1);

        // day2..day3 fits in the gap between the two existing bookings.
        assertTrue(service.reserve(CarType.SEDAN, START.plusDays(1), 1).isPresent());
    }

    @Test
    void countsPeakConcurrencyNotWindowTouches() {
        // capacity 2. Two existing reservations are back-to-back, so they are
        // NEVER active at the same instant: at most 1 car is ever in use.
        RentalService service = serviceWith(2, 0, 0);
        service.reserve(CarType.SEDAN, START, 1);              // [Jan1 .. Jan2)
        service.reserve(CarType.SEDAN, START.plusDays(1), 1);  // [Jan2 .. Jan3)

        // A request spanning the whole window peaks at 2 concurrent cars
        // (itself + whichever existing one is active), still within capacity 2.
        Optional<Reservation> result = service.reserve(CarType.SEDAN, START, 2); // [Jan1 .. Jan3)

        assertTrue(result.isPresent(),
                "peak concurrency is 2 (== capacity), so this must be granted");
    }

    // --- Requirement: a desired date AND TIME (overlap is to the minute, not rounded to whole days) ---

    @Test
    void sameDayHandoffWithHoursIsAllowed() {
        // One sedan. It is returned at 12:00 and the next rental starts at 14:00
        // the same day: the windows do not overlap, so capacity 1 suffices.
        RentalService service = serviceWith(1, 0, 0);
        LocalDateTime returnedAtNoon = START.plusHours(2);     // Jan 1, 12:00
        LocalDateTime rentedAtTwo = START.plusDays(1).plusHours(4); // Jan 2, 14:00

        assertTrue(service.reserve(CarType.SEDAN, returnedAtNoon, 1).isPresent()); // .. Jan 2, 12:00
        assertTrue(service.reserve(CarType.SEDAN, rentedAtTwo, 1).isPresent(),
                "second rental starts after the first ends (to the minute), so it fits");
    }

    @Test
    void overlapByHoursOnSameDayIsRefused() {
        // One sedan booked Jan 1 12:00 .. Jan 2 12:00. A request starting Jan 2
        // at 11:00 overlaps by an hour while the car is still out -> refused.
        RentalService service = serviceWith(1, 0, 0);
        service.reserve(CarType.SEDAN, START.plusHours(2), 1);  // Jan 1 12:00 .. Jan 2 12:00

        LocalDateTime oneHourBeforeReturn = START.plusDays(1).plusHours(1); // Jan 2, 11:00
        assertFalse(service.reserve(CarType.SEDAN, oneHourBeforeReturn, 1).isPresent(),
                "the car is still out until 12:00, so an 11:00 start conflicts");
    }

    @Test
    void rentalSpansTheRequestedNumberOfDays() {
        RentalService service = serviceWith(1, 0, 0);

        Reservation reservation = service.reserve(CarType.SEDAN, START, 4).orElseThrow();

        assertEquals(START, reservation.pickupTime());
        assertEquals(START.plusDays(4), reservation.returnTime(), "a 4-day rental ends 4 days after it starts");
    }

    @Test
    void unknownCapacityTypeTreatedAsZeroCars() {
        RentalService service = new RentalService(Map.of(CarType.SEDAN, 1), CLOCK);

        // VAN capacity was never configured -> no vans available.
        assertFalse(service.reserve(CarType.VAN, START, 1).isPresent());
    }

    // --- Input validation: invalid requests are programmer errors, not "no availability" ---

    @Test
    void rejectsNonPositiveDays() {
        RentalService service = serviceWith(1, 1, 1);

        assertThrows(IllegalArgumentException.class, () -> service.reserve(CarType.SEDAN, START, 0));
        assertThrows(IllegalArgumentException.class, () -> service.reserve(CarType.SEDAN, START, -1));
    }

    @Test
    void rejectsStartInThePast() {
        RentalService service = serviceWith(1, 1, 1); // clock fixed at START

        // One instant before "now" is an invalid request, not a "no availability" result.
        assertThrows(IllegalArgumentException.class,
                () -> service.reserve(CarType.SEDAN, START.minusSeconds(1), 1));
    }

    @Test
    void allowsStartExactlyNow() {
        RentalService service = serviceWith(1, 1, 1); // clock fixed at START

        // Start == now is not "in the past": the boundary is allowed.
        assertTrue(service.reserve(CarType.SEDAN, START, 1).isPresent());
    }

    @Test
    void rejectsNullArguments() {
        RentalService service = serviceWith(1, 1, 1);

        assertThrows(NullPointerException.class, () -> service.reserve(null, START, 1));
        assertThrows(NullPointerException.class, () -> service.reserve(CarType.SEDAN, null, 1));
    }

    @Test
    void rejectsNegativeCapacity() {
        assertThrows(IllegalArgumentException.class,
                () -> new RentalService(Map.of(CarType.SEDAN, -1)));
    }

    @Test
    void reservationsSnapshotIsUnmodifiable() {
        RentalService service = serviceWith(1, 0, 0);
        service.reserve(CarType.SEDAN, START, 1);

        assertThrows(UnsupportedOperationException.class,
                () -> service.reservations().clear());
    }
}
