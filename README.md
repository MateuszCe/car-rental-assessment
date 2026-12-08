# Car Rental — Technical Assessment

A small, in-memory simulation of a car rental system, built around
object-oriented principles. The focus is the **non-trivial core**: modelling
availability of a limited fleet over overlapping time windows, and proving that
behaviour with unit tests. There is deliberately no infrastructure (no
database, framework, or I/O) — per the brief, effort is invested in the domain
rather than boilerplate.

## Requirements → where they are proven

| Requirement                                                        | Proven by                                                             |
|--------------------------------------------------------------------|-----------------------------------------------------------------------|
| Reserve a car of a given type at a date/time for N days            | `RentalServiceTest.reservesWhenCarAvailable`                          |
| Three car types                                                    | `CarType`, `RentalServiceTest.everyTypeCanBeReservedIndependently`   |
| Number of cars of each type is limited                             | `RentalServiceTest.refusesWhenAllCarsOfTypeAreBookedForOverlappingWindow`, `capacityIsTrackedPerTypeNotShared` |
| Unit tests prove the requirements                                  | `RentalServiceTest`, `ReservationTest`                               |

## Design

- **`CarType`** — enum of `SEDAN`, `SUV`, `VAN`.
- **`Reservation`** — immutable record of one booking over a half-open window
  `[pickupTime, returnTime)`, where `returnTime = pickupTime.plusDays(days)`. Its
  `isActiveAt(instant)` answers whether the car is out at a given moment.
- **`RentalService`** — holds a capacity per type and the list of reservations.
  A request is granted when the **peak** number of reservations of that type
  active at any single instant within the requested window is below capacity.

The key insight: availability is bounded by the *peak* concurrency within the
window, not by how many existing reservations merely overlap it. Two bookings
can each overlap the window yet never be active at the same instant (e.g.
back-to-back), so they peak at one, not two. Concurrency only rises when a
reservation begins, so the busiest instant must be either the window's own
start or an existing reservation's start; we count how many reservations are
live at each such instant and take the maximum — **grant while
`peak_concurrency < capacity`**.

The half-open rule lives in `Reservation.isActiveAt(instant)`: a rental is active
for `pickupTime <= instant < returnTime`. Because the upper bound is exclusive, a
car returned exactly when the next rental begins is already free, so back-to-back
bookings of the same car are allowed.

## Key design decisions

- **No car identity.** The brief limits cars *per type*, never referring to a
  specific vehicle, so the model tracks capacity per type rather than
  individual cars. This keeps the domain focused on the real constraint
  (availability) and avoids inventing an unneeded `Car` entity. If individual
  vehicles later mattered (mileage, maintenance, specific plate), each `CarType`
  would gain a pool of identified cars and `reserve` would assign one.

- **Date *and* time, length in days.** The brief says "a desired date and
  time... for a given number of days", so start is a `LocalDateTime` and the
  window length is counted in days: `end = start.plusDays(days)`. Overlap is
  computed to the minute, not rounded to whole dates.

- **"No availability" is a result, not an error.** `reserve` returns
  `Optional<Reservation>`: `empty` means a valid request that cannot currently
  be satisfied (the caller might retry with another time or type). By contrast,
  an invalid request — non-positive `days`, `null` arguments — throws
  `IllegalArgumentException` / `NullPointerException`, because that is a
  programming error, not a business outcome. Keeping these two cases distinct
  means the caller never has to guess whether to change the dates or fix the
  code.

- **Unknown type = zero cars.** A type absent from the capacity map is treated
  as having no cars, rather than throwing — a rental with no vans configured
  simply cannot rent a van.

- **No start in the past.** A request whose `start` is before "now" is rejected
  with `IllegalArgumentException` (an invalid request, like non-positive days).
  "Now" comes from an injected `Clock`, so the rule is tested deterministically
  (`rejectsStartInThePast`, `allowsStartExactlyNow`); a start equal to now is
  allowed. The default constructor uses the system clock.

## Assumptions & tradeoffs (known limitations)

- **Single-threaded.** `reserve` is a check-then-act (read bookings, decide
  availability, append), which is not atomic: two concurrent callers could both
  observe the last free slot and both book it, overshooting capacity. The service
  therefore assumes single-threaded use. Guarding it in-process would be easy (a
  lock, ideally per `CarType` so independent types don't serialise on each other),
  but in a real deployment the atomicity belongs in the persistence layer (a
  transaction plus a uniqueness/exclusion constraint), where it survives the
  multiple application instances an in-JVM lock cannot coordinate. Left out
  deliberately to keep the focus on the availability rule.

- **Linear scan.** For each candidate instant `reserve` counts the live
  reservations of the requested type — `O(n²)` per call in the worst case. This
  was a deliberate choice of readability over micro-optimisation: at fleet scale
  (a handful of cars per type) the cost is negligible and the rule reads as its
  own definition. If the reservation set grew large, a sweep-line or a per-type
  interval index would cut this to `O(n log n)`; it is not worth the complexity
  here.

- **No cancellation / persistence / pricing.** Reservations only accumulate and
  live in memory. These were left out to keep the focus on the availability
  logic the brief highlights; each is a straightforward extension (see below).

## What I'd do with more time

The two hours went into the availability rule and its tests. With more time, in
rough priority order:

- **Cancellation & lookup.** A `cancel(reservationId)` and a way to list a
  customer's reservations — needs reservations keyed by id rather than a flat
  list.
- **Move atomicity to persistence.** Replace the in-memory list with a
  repository interface and a real store; the "can't double-book the last car"
  guarantee then lives in a DB transaction + constraint and survives multiple
  app instances, rather than the current single-instance method lock.
- **Pricing.** A rate per `CarType` × days, with a seam for discounts and
  seasonal rates.
- **Richer fleet model.** If individual vehicles start to matter (mileage,
  maintenance, a specific plate), give each `CarType` a pool of identified cars
  and have `reserve` assign one — today availability is correctly modelled per
  type, which is all the brief requires.
- **Faster overlap query.** The current count is `O(n²)` per request; at large
  scale a per-type interval index would cut that. Not worth the complexity at
  fleet size.

## Build & run

```
./mvnw test
```

The Maven Wrapper downloads Maven on first run, so only a JDK 17+ is required
(no local Maven install). If several JDKs are installed, point `JAVA_HOME` at a
17+ one, e.g. `JAVA_HOME=/path/to/jdk-21 ./mvnw test`.
