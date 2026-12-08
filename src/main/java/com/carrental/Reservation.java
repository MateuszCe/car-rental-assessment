package com.carrental;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * An immutable booking of one car over a half-open window
 * {@code [pickupTime, returnTime)}: a rental ending at {@code T} frees the car
 * at {@code T}, so a back-to-back booking starting at {@code T} does not conflict.
 */
public record Reservation(long id, CarType carType, LocalDateTime pickupTime, LocalDateTime returnTime) {

    public Reservation {
        Objects.requireNonNull(carType, "carType");
        Objects.requireNonNull(pickupTime, "pickupTime");
        Objects.requireNonNull(returnTime, "returnTime");
        if (!returnTime.isAfter(pickupTime)) {
            throw new IllegalArgumentException("returnTime must be after pickupTime: " + pickupTime + " .. " + returnTime);
        }
    }

    /**
     * @return whether the car is out at {@code instant}, under the half-open
     *         rule {@code pickupTime <= instant < returnTime} — so a rental is
     *         active from its pickup up to, but not including, its return.
     */
    public boolean isActiveAt(LocalDateTime instant) {
        return !pickupTime.isAfter(instant) && instant.isBefore(returnTime);
    }
}
