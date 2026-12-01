package io.retit.greencloudchampions.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackoffTest {

    @Test
    void delay_doublesUpToTheMaximum() {
        Backoff backoff = Backoff.first(0);
        assertEquals(Backoff.MIN_DELAY, backoff.delay());
        assertEquals(Backoff.MIN_DELAY.multipliedBy(2), backoff.next(0).delay());

        for (int i = 0; i < 10; i++) {
            backoff = backoff.next(0);
        }
        assertEquals(Backoff.MAX_DELAY, backoff.delay());
    }

    @Test
    void due_afterTheDelayFromTheLastFailure() {
        long lastFailure = 1_000;
        Backoff backoff = Backoff.first(0).next(lastFailure);
        long due = lastFailure + backoff.delay().toNanos();

        assertFalse(backoff.due(due - 1));
        assertTrue(backoff.due(due));
    }

    @Test
    void due_whenNanoTimeOverflows() {
        long now = Long.MAX_VALUE - 1;
        Backoff backoff = Backoff.first(now);
        long due = now + Backoff.MIN_DELAY.toNanos();

        assertFalse(backoff.due(now));
        assertFalse(backoff.due(due - 1));
        assertTrue(backoff.due(due));
    }
}
