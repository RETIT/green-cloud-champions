package io.retit.greencloudchampions.demo;

import io.retit.greencloudchampions.achievement.AchievementType;
import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.leaderboard.CompanySummary;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.HistoryPoint;
import io.retit.greencloudchampions.leaderboard.RankedTeam;
import io.retit.greencloudchampions.team.CloudProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class DemoDataServiceTest {

    private static final String PERIOD = "2026-01";

    private final DemoDataService demoDataService = new DemoDataService();

    @Test
    void dashboard_isOfThePeriodAndConsistent() {
        Dashboard dashboard = demoDataService.getDashboard(PERIOD);

        assertEquals(PERIOD, dashboard.period());
        assertFalse(dashboard.isEmpty());
        assertEquals(13, dashboard.summary().history().size());
        assertEquals(PERIOD, dashboard.summary().history().getLast().period());
        List<RankedTeam> teams = dashboard.leaderboard().teams();
        assertEquals(100, teams.stream().mapToDouble(RankedTeam::companySharePercent).sum(), 1e-9);
        assertTrue(teams.stream().allMatch(team -> team.reductionPercent() != null));
    }

    @Test
    void regionsAndUnknown_addUpToTheTotals() {
        Dashboard dashboard = demoDataService.getDashboard(PERIOD);

        for (RankedTeam team : dashboard.leaderboard().teams()) {
            for (CloudProvider provider : CloudProvider.values()) {
                assertEquals(team.emissions().co2KgOf(provider), co2KgOf(team.regions(), provider), 1e-9,
                        team.team().name() + " at " + provider);
            }
        }
        CompanySummary summary = dashboard.summary();
        assertEquals(summary.totalCo2Kg(), Arrays.stream(CloudProvider.values())
                .mapToDouble(provider -> co2KgOf(summary.regions(), provider))
                .sum(), 1e-9);
        assertFalse(summary.regions().unknownCo2Kg().isEmpty(), "Some emissions should have no known region");
    }

    @Test
    void dashboard_isAlwaysTheSame() {
        assertEquals(totals(), totals());
    }

    @Test
    void achievements_areRelativeToThePeriod() {
        RankedTeam delta = team(demoDataService.getDashboard(PERIOD), "Team Delta");

        assertEquals(List.of("2025-10", "2025-10", "2025-07", "2025-07", "2025-04", "2025-04"),
                delta.achievements().stream().map(AwardedAchievement::period).toList());
    }

    /** Every month of a year as the period, so that months of every length are covered. */
    @ParameterizedTest
    @ValueSource(strings = {"2026-01", "2026-02", "2026-03", "2026-04", "2026-05", "2026-06",
            "2026-07", "2026-08", "2026-09", "2026-10", "2026-11", "2026-12"})
    void achievements_areEarnedByTheEmissionsOfTheirMonth(String period) {
        List<RankedTeam> teams = demoDataService.getDashboard(period).leaderboard().teams();

        for (RankedTeam team : teams) {
            for (AwardedAchievement achievement : team.achievements()) {
                String month = achievement.period();
                String name = team.team().name();
                switch (achievement.type()) {
                    case HIGHEST_REDUCTION -> assertEquals(name,
                            largestPositive(teams, t -> reductionPercent(t, month)), achievement + " of " + name);
                    case MOST_CO2_SAVED -> assertEquals(name,
                            largestPositive(teams, t -> savedKg(t, month)), achievement + " of " + name);
                    case PERSONAL_BEST -> assertTrue(isPersonalBest(team, month), achievement + " of " + name);
                    default -> fail("Unexpected " + achievement + " of " + name);
                }
            }
        }
    }

    @Test
    void personalBest_isAwardedWhenEarned() {
        RankedTeam gamma = team(demoDataService.getDashboard(PERIOD), "Team Gamma");

        assertTrue(gamma.achievements().stream()
                .anyMatch(achievement -> achievement.type() == AchievementType.PERSONAL_BEST
                        && achievement.period().equals("2025-11")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-01", "2026-02", "2026-06", "2026-07", "2026-11", "2026-12"})
    void gamma_hasTheMostAchievements(String period) {
        RankedTeam mostAchievements = demoDataService.getDashboard(period).leaderboard().teams().stream()
                .max(Comparator.comparingInt(team -> team.achievements().size()))
                .orElseThrow();

        assertEquals("Team Gamma", mostAchievements.team().name());
    }

    @Test
    void noReductionAwards_whenEveryTeamsEmissionsIncrease() {
        List<RankedTeam> teams = demoDataService.getDashboard("2026-02").leaderboard().teams();

        assertTrue(teams.stream().allMatch(team -> reductionPercent(team, "2026-02") < 0));
        assertTrue(teams.stream().flatMap(team -> team.achievements().stream())
                .noneMatch(achievement -> achievement.period().equals("2026-02")));
    }

    @Test
    void noPersonalBest_whenLessThanTheRequiredReduction() {
        RankedTeam gamma = team(demoDataService.getDashboard("2026-04"), "Team Gamma");

        assertFalse(isPersonalBest(gamma, "2026-02"));
        assertTrue(gamma.achievements().stream()
                .noneMatch(achievement -> achievement.type() == AchievementType.PERSONAL_BEST));
    }

    @Test
    void personalBest_forExactlyTheRequiredReduction() {
        long delta = 4L;
        // Per day: 0.5 kg in January, the lowest so far, and 0.475 kg in February
        Map<Long, Map<String, Emissions>> emissions = Map.of(delta, Map.of(
                "2025-08", total(31), "2025-09", total(30), "2025-10", total(31), "2025-11", total(30),
                "2025-12", total(31), "2026-01", total(15.5), "2026-02", total(13.3)));

        assertTrue(DemoDataService.isEarned(AchievementType.PERSONAL_BEST, delta, "2026-02", emissions));
    }

    /**
     * The demo data has no such case: no candidate with a positive reduction is beaten by
     * another team. So the rule is tested on data of its own.
     */
    @Test
    void noReductionAwards_whenAnotherTeamReducesMore() {
        long delta = 4L;
        long gamma = 3L;
        // Per day: Delta from 10 to 9 kg, Gamma from 20 to 12 kg
        Map<Long, Map<String, Emissions>> emissions = Map.of(
                delta, Map.of("2026-01", total(310), "2026-02", total(252)),
                gamma, Map.of("2026-01", total(620), "2026-02", total(336)));

        assertEquals(10.0, reductionPercent(emissions.get(delta)), 1e-9);
        assertEquals(40.0, reductionPercent(emissions.get(gamma)), 1e-9);
        assertEquals(28.0, savedKg(emissions.get(delta)), 1e-9);
        assertEquals(224.0, savedKg(emissions.get(gamma)), 1e-9);
        assertFalse(DemoDataService.isEarned(AchievementType.HIGHEST_REDUCTION, delta, "2026-02", emissions));
        assertFalse(DemoDataService.isEarned(AchievementType.MOST_CO2_SAVED, delta, "2026-02", emissions));
        assertTrue(DemoDataService.isEarned(AchievementType.HIGHEST_REDUCTION, gamma, "2026-02", emissions));
        assertTrue(DemoDataService.isEarned(AchievementType.MOST_CO2_SAVED, gamma, "2026-02", emissions));
        // Without the competitor, Delta's reduction suffices
        Map<Long, Map<String, Emissions>> deltaOnly = Map.of(delta, emissions.get(delta));
        assertTrue(DemoDataService.isEarned(AchievementType.HIGHEST_REDUCTION, delta, "2026-02", deltaOnly));
        assertTrue(DemoDataService.isEarned(AchievementType.MOST_CO2_SAVED, delta, "2026-02", deltaOnly));
    }

    @Test
    void highestReduction_countsTeamsWithoutATotalInTheCompanysEmissions() {
        long delta = 4L;
        long gamma = 3L;
        long beta = 2L;
        // Delta has 1.02 % of the previous month's emissions without Beta, but 0.24 % with it
        Map<Long, Map<String, Emissions>> emissions = Map.of(
                delta, Map.of("2026-01", total(3.1), "2026-02", total(1.4)),
                gamma, Map.of("2026-01", total(300), "2026-02", total(250)),
                beta, Map.of("2026-01", total(1000), "2026-02", Emissions.NONE));

        assertFalse(DemoDataService.isEarned(AchievementType.HIGHEST_REDUCTION, delta, "2026-02", emissions));
        assertTrue(DemoDataService.isEarned(AchievementType.HIGHEST_REDUCTION, gamma, "2026-02", emissions));
    }

    private static Emissions total(double co2Kg) {
        return Emissions.ofProviders(co2Kg, null, null);
    }

    /** From 2026-01 to 2026-02, based on daily averages. */
    private static double reductionPercent(Map<String, Emissions> emissions) {
        double before = emissions.get("2026-01").totalCo2Kg() / 31;
        double now = emissions.get("2026-02").totalCo2Kg() / 28;
        return (before - now) / before * 100;
    }

    /** In 2026-02 vs. the daily rate of 2026-01. */
    private static double savedKg(Map<String, Emissions> emissions) {
        double before = emissions.get("2026-01").totalCo2Kg() / 31;
        double now = emissions.get("2026-02").totalCo2Kg() / 28;
        return (before - now) * 28;
    }

    /** The name of the team with the largest positive value, or null if none is positive. */
    private static String largestPositive(List<RankedTeam> teams, Function<RankedTeam, Double> value) {
        return teams.stream()
                .filter(team -> value.apply(team) != null && value.apply(team) > 0)
                .max(Comparator.comparingDouble(value::apply))
                .map(team -> team.team().name())
                .orElse(null);
    }

    /** Vs. the month before, based on daily averages; positive = reduction. */
    private static Double reductionPercent(RankedTeam team, String month) {
        Double before = perDay(team, Periods.previous(month));
        Double now = perDay(team, month);
        return before == null || now == null ? null : (before - now) / before * 100;
    }

    /** Vs. the previous month's daily rate over the days of {@code month}. */
    private static Double savedKg(RankedTeam team, String month) {
        Double before = perDay(team, Periods.previous(month));
        Double now = perDay(team, month);
        return before == null || now == null ? null : (before - now) * Periods.lengthInDays(month);
    }

    /** At least 5 % below the lowest of at least 6 earlier months in the history. */
    private static boolean isPersonalBest(RankedTeam team, String month) {
        List<Double> earlier = team.history().stream()
                .filter(point -> point.period().compareTo(month) < 0)
                .map(point -> perDay(team, point.period()))
                .toList();
        if (earlier.size() < 6) {
            return false;
        }
        double best = Collections.min(earlier);
        return (best - perDay(team, month)) / best * 100 >= 5;
    }

    private static Double perDay(RankedTeam team, String period) {
        return team.history().stream()
                .filter(point -> point.period().equals(period))
                .map(HistoryPoint::emissions)
                .map(Emissions::totalCo2Kg)
                .findFirst()
                .map(co2Kg -> co2Kg / Periods.lengthInDays(period))
                .orElse(null);
    }

    private static RankedTeam team(Dashboard dashboard, String name) {
        return dashboard.leaderboard().teams().stream()
                .filter(team -> team.team().name().equals(name))
                .findFirst().orElseThrow();
    }

    private static double co2KgOf(EmissionsByRegion byRegion, CloudProvider provider) {
        return byRegion.regions().stream()
                .filter(region -> region.provider() == provider)
                .mapToDouble(Region::co2Kg)
                .sum()
                + byRegion.unknownCo2Kg().getOrDefault(provider, 0.0);
    }

    private List<Double> totals() {
        return demoDataService.getDashboard(PERIOD).leaderboard().teams().stream()
                .map(team -> team.emissions().totalCo2Kg())
                .toList();
    }
}
