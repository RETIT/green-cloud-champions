package io.retit.greencloudchampions.achievement;

import io.retit.greencloudchampions.emissions.Reductions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AchievementLimitsTest {

    /** As doubles, each of these reductions is slightly below the limit. */
    @ParameterizedTest
    @CsvSource(textBlock = """
            2,  232.5, 205.8
            5,  15.5,  13.3
            10, 15.5,  12.6
            20, 108.5, 78.4
            25, 21.7,  14.7
            50, 21.7,  9.8
            """)
    void reaches_aReductionOfExactlyTheLimit(double limit, double january, double february) {
        assertTrue(AchievementService.reaches(Reductions.fromPrevious("2026-02", january, february), limit));
    }

    @Test
    void reaches_notBelowTheLimit() {
        assertFalse(AchievementService.reaches(1.999999, 2));
        assertFalse(AchievementService.reaches(null, 2));
    }

    @Test
    void highestReductionCompetitors_includeATeamWithExactlyTheMinShare() {
        // 1% of 69488.83 kg
        Predicate<Double> competes = AchievementService.highestReductionCompetitors(
                List.of(694.8883, 61226.6081, 7567.3336));

        assertTrue(competes.test(694.8883));
        assertFalse(competes.test(694.8882));
        assertFalse(competes.test(null));
    }
}
