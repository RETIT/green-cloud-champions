package io.retit.greencloudchampions.emissions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ReductionsTest {

    @ParameterizedTest
    @CsvSource(textBlock = """
            # 1.234567 kg per day
            2026-02, 38.2716,     34.5679
            2026-03, 34.5679,     38.2716
            2026-04, 38.2716,     37.0370
            # Sums of several rounded amounts
            2026-03, 34.5681,     38.2713
            2026-08, 100000.0001, 100000.0004
            # No emissions
            2026-08, 0,           0
            """)
    void fromPrevious_ofEqualDailyEmissions_isZeroDespiteRounding(String period, double previous, double current) {
        assertEquals(0.0, Reductions.fromPrevious(period, previous, current));
        assertEquals(0.0, Reductions.savedKgFromPrevious(period, previous, current));
    }

    @Test
    void fromPrevious_ofASmallChange_isNotZero() {
        assertEquals(1e-5, Reductions.fromPrevious("2026-08", 100_000.0, 99_999.99), 1e-12);
        assertEquals(-0.01, Reductions.savedKgFromPrevious("2026-08", 100_000.0, 100_000.01), 1e-9);
    }

    @Test
    void fromPrevious_withoutAPreviousTotal_isNull() {
        assertNull(Reductions.fromPrevious("2026-08", null, 1.0));
        assertNull(Reductions.fromPrevious("2026-08", 0.0, 50.0));
        assertNull(Reductions.savedKgFromPrevious("2026-08", null, 1.0));
    }

    @Test
    void savedKgFromPrevious_ofAPreviousTotalOfZero_isTheDifference() {
        assertEquals(0.0, Reductions.savedKgFromPrevious("2026-08", 0.0, 0.0));
        assertEquals(-50.0, Reductions.savedKgFromPrevious("2026-08", 0.0, 50.0), 1e-9);
    }
}
