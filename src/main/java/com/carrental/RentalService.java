package com.carrental;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * In-memory car rental system. Availability is tracked per {@link CarType}, not
 * per individual vehicle. Single-threaded; see README for the design rationale,
 * tradeoffs and known limitations.
 */
public class RentalService {

    private final Map<CarType, Integer> capacity;
    private final Clock clock;
    private final List<Reservation> reservations = new ArrayList<>();
    private long nextId = 1;

    /** Uses the system clock; see {@link #RentalService(Map, Clock)}. */
    public RentalService(Map<CarType, Integer> capacity) {
        this(capacity, Clock.systemDefaultZone());
    }

    /**
     * @param capacity cars available per type; absent types are treated as zero,
     *                 and capacities must be non-negative
     * @param clock    source of "now" for the no-past-start rule; injected so the
     *                 rule is testable deterministically
     */
    public RentalService(Map<CarType, Integer> capacity, Clock clock) {
        Objects.requireNonNull(capacity, "capacity");
        this.clock = Objects.requireNonNull(clock, "clock");
        EnumMap<CarType, Integer> copy = new EnumMap<>(CarType.class);
        for (Map.Entry<CarType, Integer> entry : capacity.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "capacity key");
            int value = Objects.requireNonNull(entry.getValue(), "capacity value");
            if (value < 0) {
                throw new IllegalArgumentException("capacity must be non-negative for " + entry.getKey());
            }
            copy.put(entry.getKey(), value);
        }
        this.capacity = copy;
    }

    /**
     * Reserve a car of the given type starting at {@code start} for
     * {@code days} days.
     *
     * @param type  the kind of car to reserve; must not be {@code null}
     * @param start the moment the rental begins; must not be {@code null}
     * @param days  the rental length in days; must be positive
     * @return the created {@link Reservation}, or {@link Optional#empty()} if no
     *         car of that type is available for the whole requested window
     * @throws IllegalArgumentException if {@code days <= 0} or {@code start} is
     *         in the past (both invalid requests, as opposed to a valid request
     *         that simply cannot be satisfied); a start equal to "now" is allowed
     * @throws NullPointerException     if {@code type} or {@code start} is null
     */
    public Optional<Reservation> reserve(CarType type, LocalDateTime start, int days) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(start, "start");
        if (days <= 0) {
            throw new IllegalArgumentException("days must be positive: " + days);
        }
        if (start.isBefore(LocalDateTime.now(clock))) {
            throw new IllegalArgumentException("start must not be in the past: " + start);
        }

        LocalDateTime end = start.plusDays(days);
        if (peakConcurrency(type, start, end) >= capacityOf(type)) {
            return Optional.empty();
        }

        Reservation reservation = new Reservation(nextId++, type, start, end);
        reservations.add(reservation);
        return Optional.of(reservation);
    }

    /** @return an unmodifiable snapshot of all reservations made so far. */
    public List<Reservation> reservations() {
        return List.copyOf(reservations);
    }

    private int capacityOf(CarType type) {
        return capacity.getOrDefault(type, 0);
    }

    /**
     * Peak number of reservations of {@code type} active at once within
     * {@code [windowStart, windowEnd)}. Concurrency only rises when a reservation
     * begins, so the busiest instant is the window's start or an existing start
     * inside it; we count live reservations at each and take the maximum.
     */
    private int peakConcurrency(CarType type, LocalDateTime windowStart, LocalDateTime windowEnd) {
        List<LocalDateTime> candidateInstants = new ArrayList<>();
        candidateInstants.add(windowStart);
        for (Reservation reservation : reservations) {
            if (reservation.carType() == type
                    && !reservation.pickupTime().isBefore(windowStart)
                    && reservation.pickupTime().isBefore(windowEnd)) {
                candidateInstants.add(reservation.pickupTime());
            }
        }

        int peak = 0;
        for (LocalDateTime instant : candidateInstants) {
            int active = 0;
            for (Reservation reservation : reservations) {
                if (reservation.carType() == type && reservation.isActiveAt(instant)) {
                    active++;
                }
            }
            peak = Math.max(peak, active);
        }
        return peak;
    }
}
