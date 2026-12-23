package io.retit.greencloudchampions.demo;

import io.retit.greencloudchampions.achievement.AchievementType;
import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.emissions.EmissionsByRegion;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.leaderboard.CompanySummary;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.RankedTeam;
import io.retit.greencloudchampions.team.CloudProvider;
import io.retit.greencloudchampions.web.model.SortOrder;
import io.retit.greencloudchampions.web.model.TeamCard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static io.retit.greencloudchampions.achievement.AchievementType.HIGHEST_REDUCTION;
import static io.retit.greencloudchampions.achievement.AchievementType.MOST_CO2_SAVED;
import static io.retit.greencloudchampions.achievement.AchievementType.PERSONAL_BEST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @ParameterizedTest
    @ValueSource(strings = {"2026-01", "2026-02", "2026-03", "2026-04", "2026-05", "2026-06",
            "2026-07", "2026-08", "2026-09", "2026-10", "2026-11", "2026-12"})
    void everyTeam_hasADifferentRankInEachSortOrder(String period) {
        for (TeamCard card : TeamCard.listOf(demoDataService.getDashboard(period).leaderboard().teams())) {
            assertEquals(SortOrder.values().length,
                    card.ranks().stream().map(TeamCard.Rank::rank).distinct().count(),
                    card.name() + " has " + card.ranks());
        }
    }

    /**
     * To review whenever the sample emissions or the rules change: each team should have some
     * achievements, whichever month is the latest.
     */
    @ParameterizedTest
    @ValueSource(strings = {"2026-01", "2026-02", "2026-03", "2026-04", "2026-05", "2026-06",
            "2026-07", "2026-08", "2026-09", "2026-10", "2026-11", "2026-12"})
    void achievements_areOfTheseMonthsAgo(String period) {
        Map<String, Map<AchievementType, List<Long>>> expected = Map.of(
                "Team Alpha", Map.of(
                        HIGHEST_REDUCTION, List.of(1L, 5L, 8L, 9L, 11L),
                        MOST_CO2_SAVED, List.of(11L),
                        PERSONAL_BEST, List.of(1L)),
                "Team Beta", Map.of(
                        HIGHEST_REDUCTION, List.of(3L, 10L),
                        MOST_CO2_SAVED, List.of(1L, 3L, 8L)),
                "Team Gamma", Map.of(
                        HIGHEST_REDUCTION, List.of(0L, 2L, 4L, 7L),
                        MOST_CO2_SAVED, List.of(10L),
                        PERSONAL_BEST, List.of(2L, 4L)),
                "Team Delta", Map.of(
                        MOST_CO2_SAVED, List.of(0L, 2L, 4L, 5L, 7L, 9L),
                        PERSONAL_BEST, List.of(2L)));

        assertEquals(expected, demoDataService.getDashboard(period).leaderboard().teams().stream()
                .collect(Collectors.toMap(team -> team.team().name(), team -> team.achievements().stream()
                        .collect(Collectors.groupingBy(AwardedAchievement::type,
                                Collectors.mapping(achievement -> monthsAgo(achievement, period),
                                        Collectors.toList()))))));
    }

    @Test
    void achievements_haveTheValueAwardedFor() {
        RankedTeam gamma = demoDataService.getDashboard(PERIOD).leaderboard().teams().stream()
                .filter(team -> team.team().name().equals("Team Gamma"))
                .findFirst().orElseThrow();

        AwardedAchievement champion = gamma.achievements().getFirst();
        assertEquals(HIGHEST_REDUCTION, champion.type());
        assertEquals(gamma.reductionPercent(), champion.measuredValue(), 1e-9);
    }

    private static long monthsAgo(AwardedAchievement achievement, String period) {
        return ChronoUnit.MONTHS.between(Periods.toYearMonth(achievement.period()), Periods.toYearMonth(period));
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
