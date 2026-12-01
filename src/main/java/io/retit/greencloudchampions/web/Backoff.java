package io.retit.greencloudchampions.web;

import java.time.Duration;

/**
 * When to try again after failures in a row: {@link #MIN_DELAY} after the first, doubling
 * with every further one up to {@link #MAX_DELAY}.
 *
 * @param failedAt in nanoseconds, on the clock of the {@code now} arguments
 */
record Backoff(Duration delay, long failedAt) {

    static final Duration MIN_DELAY = Duration.ofSeconds(30);

    static final Duration MAX_DELAY = Duration.ofMinutes(30);

    /** After the first failure in a row. */
    static Backoff first(long now) {
        return new Backoff(MIN_DELAY, now);
    }

    Backoff next(long now) {
        Duration doubled = delay.multipliedBy(2);
        return new Backoff(doubled.compareTo(MAX_DELAY) < 0 ? doubled : MAX_DELAY, now);
    }

    boolean due(long now) {
        return now - failedAt >= delay.toNanos();
    }
}
