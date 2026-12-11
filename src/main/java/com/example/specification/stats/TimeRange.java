package com.example.specification.stats;

import java.time.Instant;
import java.util.Objects;

/** A half-open time interval: {@code from} inclusive, {@code to} exclusive. */
public record TimeRange(Instant from, Instant to) {

    public TimeRange {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (!from.isBefore(to)) {
            throw new IllegalArgumentException("TimeRange 'from' must be before 'to': " + from + " / " + to);
        }
    }
}
