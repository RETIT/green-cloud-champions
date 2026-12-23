package io.retit.greencloudchampions.achievement;

import io.retit.greencloudchampions.achievement.AchievementRules.Award;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.Reductions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AchievementRulesTest {

    private static final Long ALPHA = 1L;
    private static final Long BETA = 2L;
    private static final Long GAMMA = 3L;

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
        assertTrue(AchievementRules.reaches(Reductions.fromPrevious("2026-02", january, february), limit));
    }

    @Test
    void reaches_notBelowTheLimit() {
        assertFalse(AchievementRules.reaches(1.999999, 2));
        assertFalse(AchievementRules.reaches(null, 2));
    }

    @Test
    void highestReductionCompetitors_includeATeamWithExactlyTheMinShare() {
        // 1% of 69488.83 kg
        Predicate<Double> competes = AchievementRules.highestReductionCompetitors(
                List.of(694.8883, 61226.6081, 7567.3336));

        assertTrue(competes.test(694.8883));
        assertFalse(competes.test(694.8882));
        assertFalse(competes.test(null));
    }

    @Test
    void highestReduction_countsTeamsWithoutATotalInTheCompanysEmissions() {
        // Alpha has 1.02 % of the previous month's emissions without Gamma, but 0.24 % with it
        Map<Long, Map<String, Emissions>> emissions = Map.of(
                ALPHA, Map.of("2026-01", total(3.1), "2026-02", total(1.4)),
                BETA, Map.of("2026-01", total(300), "2026-02", total(250)),
                GAMMA, Map.of("2026-01", total(1000), "2026-02", Emissions.NONE));

        assertEquals(List.of(BETA), teamsAwarded(AchievementType.HIGHEST_REDUCTION, "2026-02", emissions));
    }

    /** As doubles, the reductions of Alpha are slightly larger. */
    @ParameterizedTest
    @CsvSource({"HIGHEST_REDUCTION, 300, 270", "MOST_CO2_SAVED, 1000, 990"})
    void sameReduction_isAwardedToTheLowestTotal(AchievementType type, double july, double august) {
        Map<Long, Map<String, Emissions>> emissions = Map.of(
                ALPHA, Map.of("2026-07", total(july), "2026-08", total(august)),
                BETA, Map.of("2026-07", total(100), "2026-08", total(90)));

        assertEquals(List.of(BETA), teamsAwarded(type, "2026-08", emissions));
    }

    @Test
    void personalBest_forExactlyTheRequiredReduction() {
        // Per day: 0.5 kg in January, the lowest so far, and 0.475 kg in February
        Map<Long, Map<String, Emissions>> emissions = Map.of(ALPHA, Map.of(
                "2025-08", total(31), "2025-09", total(30), "2025-10", total(31), "2025-11", total(30),
                "2025-12", total(31), "2026-01", total(15.5), "2026-02", total(13.3)));

        assertEquals(List.of(ALPHA), teamsAwarded(AchievementType.PERSONAL_BEST, "2026-02", emissions));
    }

    @Test
    void personalBest_ignoresLaterPeriods() {
        Map<Long, Map<String, Emissions>> emissions = Map.of(ALPHA, Map.of(
                "2025-08", total(31), "2025-09", total(30), "2025-10", total(31), "2025-11", total(30),
                "2025-12", total(31), "2026-01", total(31), "2026-02", total(14), "2026-03", total(3.1)));

        assertEquals(List.of(ALPHA), teamsAwarded(AchievementType.PERSONAL_BEST, "2026-02", emissions));
    }

    @Test
    void greenStreak_isNotAwardedAgainInTheSameStreakOfTheTeam() {
        Map<String, Emissions> fourReductions = Map.of("2025-12", total(3100), "2026-01", total(2790),
                "2026-02", total(2240), "2026-03", total(2170), "2026-04", total(1800));
        Map<Long, Map<String, Emissions>> emissions = Map.of(ALPHA, fourReductions, BETA, fourReductions);
        List<Award> earlier = List.of(
                new Award(ALPHA, AchievementType.GREEN_STREAK, "2026-03", 3, null),
                new Award(BETA, AchievementType.GREEN_STREAK, "2025-12", 3, null));

        assertEquals(List.of(new Award(BETA, AchievementType.GREEN_STREAK, "2026-04", 3, null)),
                AchievementRules.evaluate("2026-04", emissions, earlier).stream()
                        .filter(award -> award.type() == AchievementType.GREEN_STREAK)
                        .toList());
    }

    @Test
    void criteria_describesEveryRuleBasedTypeWithItsThresholds() {
        for (AchievementType type : AchievementType.values()) {
            if (type != AchievementType.CUSTOM) {
                String criteria = AchievementRules.criteria(type);
                assertNotNull(criteria, type + " should have criteria");
                assertFalse(criteria.isBlank(), type + " should have criteria");
            }
        }
        assertEquals("At least 20% less CO₂e per day than on average over the previous 3 months.",
                AchievementRules.criteria(AchievementType.BIG_SAVER));
        assertEquals("3, 6 or 12 months in a row with at least 2% less CO₂e per day than in the month before.",
                AchievementRules.criteria(AchievementType.GREEN_STREAK));
        assertEquals("At least 10, 25 or 50% less CO₂e per day over a calendar year than over the year before.",
                AchievementRules.criteria(AchievementType.ANNUAL_IMPROVER));
    }

    @Test
    void tier_countsTheThresholdsReached() {
        assertEquals(1, AchievementRules.tier(AchievementType.GREEN_STREAK, 3));
        assertEquals(2, AchievementRules.tier(AchievementType.GREEN_STREAK, 6));
        assertEquals(3, AchievementRules.tier(AchievementType.GREEN_STREAK, 12));
        assertEquals(2, AchievementRules.tier(AchievementType.ANNUAL_IMPROVER, 25));
        assertEquals(2, AchievementRules.tier(AchievementType.GREEN_STREAK, 9),
                "A streak between two of the current thresholds should count the ones it reaches");
    }

    @Test
    void tier_isNullWithoutThresholds() {
        assertNull(AchievementRules.tier(AchievementType.GREEN_STREAK, null));
        assertNull(AchievementRules.tier(AchievementType.GREEN_STREAK, 2),
                "A streak below the lowest threshold reaches no tier");
        assertNull(AchievementRules.tier(AchievementType.BIG_SAVER, null));
        assertNull(AchievementRules.tier(AchievementType.CUSTOM, null));
    }

    @Test
    void criteria_isNullForCustomAchievements() {
        assertNull(AchievementRules.criteria(AchievementType.CUSTOM),
                "Custom achievements are described per award by an admin");
    }

    private static List<Long> teamsAwarded(AchievementType type, String period,
                                           Map<Long, Map<String, Emissions>> emissions) {
        return AchievementRules.evaluate(period, emissions, List.of()).stream()
                .filter(award -> award.type() == type)
                .map(Award::teamId)
                .toList();
    }

    private static Emissions total(double co2Kg) {
        return Emissions.ofProviders(co2Kg, null, null);
    }
}
