package io.retit.greencloudchampions.leaderboard;

import io.retit.greencloudchampions.achievement.AchievementType;
import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator.TeamEmissions;
import io.retit.greencloudchampions.team.TeamInfo;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static io.retit.greencloudchampions.team.CloudProvider.AWS;
import static io.retit.greencloudchampions.team.CloudProvider.AZURE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LeaderboardCalculatorTest {

    /** 31 days, like the month before. */
    private static final String PERIOD = "2026-08";
    private static final String PREVIOUS = "2026-07";

    @Test
    void leaderboard_ranksTheLowestEmissionsFirst() {
        List<RankedTeam> leaderboard = calculator(
                team(1, Map.of(PREVIOUS, total(50))),
                team(2, Map.of(PERIOD, total(null))),
                team(3, Map.of(PERIOD, total(300))),
                team(4, Map.of(PERIOD, total(100))),
                team(5, Map.of(PERIOD, total(0))))
                .leaderboard(Map.of()).teams();

        assertEquals(List.of(5L, 4L, 3L, 2L, 1L), leaderboard.stream().map(e -> e.team().id()).toList(),
                "Teams without emissions should be at the bottom, those without an entry last");
        assertEquals(List.of(1, 2, 3, 4, 5), leaderboard.stream().map(RankedTeam::rank).toList());
    }

    @Test
    void leaderboard_comparesWithTheCompanyAndThePreviousPeriod() {
        RankedTeam entry = calculator(
                team(1, Map.of(PREVIOUS, total(100), PERIOD, total(75))),
                team(2, Map.of(PERIOD, total(225))))
                .leaderboard(Map.of()).teams().getFirst();

        assertEquals(75, entry.emissions().totalCo2Kg());
        assertEquals(100, entry.previousCo2Kg());
        assertEquals(25, entry.reductionPercent(), 1e-9);
        assertEquals(25, entry.savedCo2Kg(), 1e-9);
        assertEquals(25, entry.companySharePercent(), 1e-9);
    }

    @Test
    void leaderboard_savesAtThePreviousDailyRate() {
        RankedTeam entry = new LeaderboardCalculator("2026-02", List.of(),
                List.of(team(1, Map.of("2026-01", total(310), "2026-02", total(252)))))
                .leaderboard(Map.of()).teams().getFirst();

        assertEquals(28, entry.savedCo2Kg(), 1e-9, "1 kg per day less than in January, over February's 28 days");
    }

    @Test
    void leaderboard_withoutDataForThePeriod_hasOnlyTheHistory() {
        RankedTeam entry = calculator(team(1, Map.of(PREVIOUS, total(100))))
                .leaderboard(Map.of()).teams().getFirst();

        assertNull(entry.emissions().totalCo2Kg());
        assertNull(entry.previousCo2Kg());
        assertNull(entry.reductionPercent());
        assertNull(entry.savedCo2Kg());
        assertNull(entry.companySharePercent());
        assertEquals(List.of(PREVIOUS, PERIOD), entry.history().stream().map(HistoryPoint::period).toList());
        assertEquals(100, entry.history().getFirst().emissions().totalCo2Kg());
        assertNull(entry.history().getLast().emissions().totalCo2Kg());
    }

    @Test
    void leaderboard_withoutEmissions_hasNoShares() {
        assertNull(calculator(team(1, Map.of(PERIOD, total(0)))).leaderboard(Map.of())
                .teams().getFirst().companySharePercent());
    }

    @Test
    void leaderboard_assignsTheAchievements() {
        List<AwardedAchievement> achievements = List.of(new AwardedAchievement(
                1L, AchievementType.CUSTOM, "Hero", null, null, null, PERIOD, null, null, null));
        List<RankedTeam> leaderboard = calculator(
                team(1, Map.of(PERIOD, total(1))), team(2, Map.of(PERIOD, total(2))))
                .leaderboard(Map.of(2L, achievements)).teams();

        assertEquals(List.of(), leaderboard.getFirst().achievements());
        assertSame(achievements, leaderboard.getLast().achievements());
    }

    @Test
    void leaderboard_splitsTheEmissionsOfThePeriodByRegion() {
        List<RankedTeam> leaderboard = calculator(
                team(1, Map.of(PERIOD, Emissions.ofProviders(10.0, 5.0, null)),
                        List.of(new Region(AWS, "eu-central-1", 10))),
                team(2, Map.of(PREVIOUS, total(100))))
                .leaderboard(Map.of()).teams();

        assertEquals(new EmissionsByRegion(List.of(new Region(AWS, "eu-central-1", 10)), Map.of(AZURE, 5.0)),
                leaderboard.getFirst().regions());
        assertEquals(EmissionsByRegion.NONE, leaderboard.getLast().regions());
    }

    @Test
    void summary_addsUpTheRegionsOfAllTeams() {
        CompanySummary summary = calculator(
                team(1, Map.of(PERIOD, Emissions.ofProviders(10.0, 5.0, null)),
                        List.of(new Region(AWS, "eu-central-1", 10))),
                team(2, Map.of(PERIOD, Emissions.ofProviders(4.0, null, null)),
                        List.of(new Region(AWS, "eu-central-1", 3))))
                .summary();

        assertEquals(new EmissionsByRegion(List.of(new Region(AWS, "eu-central-1", 13)), Map.of(AWS, 1.0, AZURE, 5.0)),
                summary.regions());
        assertTrue(summary.hasRegionData());
    }

    @Test
    void summary_withoutAnyRegions_hasNoRegionData() {
        CompanySummary summary = calculator(team(1, Map.of(PERIOD, total(10)))).summary();

        assertEquals(new EmissionsByRegion(List.of(), Map.of(AWS, 10.0)), summary.regions());
        assertFalse(summary.hasRegionData());
    }

    @Test
    void summary_comparesOnlyTeamsWithDataForThePeriod() {
        CompanySummary summary = calculator(
                team(1, Map.of(PREVIOUS, total(100), PERIOD, total(90))),
                team(2, Map.of(PREVIOUS, total(500))),
                team(3, Map.of(PERIOD, total(10))))
                .summary();

        assertEquals(PERIOD, summary.period());
        assertEquals(100, summary.totalCo2Kg());
        assertEquals(100, summary.previousTotalCo2Kg());
        assertEquals(0, summary.reductionPercent(), 1e-9);
        assertEquals(3, summary.teamCount());
    }

    @Test
    void summary_addsUpTheHistoryPerProvider() {
        CompanySummary summary = calculator(
                team(1, Map.of(PERIOD, Emissions.ofProviders(1.0, null, 2.0))),
                team(2, Map.of(PERIOD, Emissions.ofProviders(10.0, null, null))))
                .summary();

        Emissions current = summary.history().getLast().emissions();
        assertEquals(13, current.totalCo2Kg());
        assertEquals(11, current.awsCo2Kg());
        assertNull(current.azureCo2Kg());
        assertEquals(2, current.gcpCo2Kg());
        assertNull(summary.history().getFirst().emissions().totalCo2Kg(), "No data rather than zero emissions");
    }

    @Test
    void summary_withoutPreviousData_hasNoReduction() {
        for (int co2Kg : List.of(10, 0)) {
            CompanySummary summary = calculator(team(1, Map.of(PERIOD, total(co2Kg)))).summary();
            assertNull(summary.previousTotalCo2Kg());
            assertNull(summary.reductionPercent());
        }
    }

    @Test
    void dashboard_hasTheSummaryAndTheLeaderboard() {
        LeaderboardCalculator calculator = calculator(
                team(1, Map.of(PERIOD, Emissions.ofProviders(10.0, 5.0, null)),
                        List.of(new Region(AWS, "eu-central-1", 10))),
                team(2, Map.of(PREVIOUS, total(5), PERIOD, total(4)),
                        List.of(new Region(AWS, "eu-central-1", 3))));
        Map<Long, List<AwardedAchievement>> achievements = Map.of(2L, List.of(new AwardedAchievement(
                1L, AchievementType.CUSTOM, "Hero", null, null, null, PERIOD, null, null, null)));

        Dashboard dashboard = calculator.dashboard(achievements);

        assertEquals(calculator.summary(), dashboard.summary());
        assertEquals(calculator.leaderboard(achievements), dashboard.leaderboard());
    }

    private static LeaderboardCalculator calculator(TeamEmissions... teams) {
        return new LeaderboardCalculator(PERIOD, List.of(PREVIOUS, PERIOD), List.of(teams));
    }

    private static TeamEmissions team(long id, Map<String, Emissions> byPeriod) {
        return team(id, byPeriod, List.of());
    }

    private static TeamEmissions team(long id, Map<String, Emissions> byPeriod, List<Region> regions) {
        return new TeamEmissions(new TeamInfo(id, "Team " + id, "#123456", "🌱"), byPeriod, regions);
    }

    private static Emissions total(Integer co2Kg) {
        return Emissions.ofProviders(co2Kg != null ? co2Kg.doubleValue() : null, null, null);
    }
}
