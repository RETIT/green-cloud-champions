package io.retit.greencloudchampions.demo;

import io.retit.greencloudchampions.achievement.AchievementType;
import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.RankedTeam;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;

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
    void dashboard_isAlwaysTheSame() {
        assertEquals(totals(), totals());
    }

    @Test
    void achievements_areRelativeToThePeriod() {
        RankedTeam delta = team(demoDataService.getDashboard(PERIOD), "Team Delta");

        assertEquals(List.of("2025-10", "2025-10", "2025-07", "2025-07", "2025-04", "2025-04"),
                delta.achievements().stream().map(AwardedAchievement::period).toList());
    }

    @Test
    void achievements_matchTheEmissions() {
        List<RankedTeam> teams = demoDataService.getDashboard(PERIOD).leaderboard().teams();

        RankedTeam largestReduction = teams.stream()
                .max(Comparator.comparingDouble(RankedTeam::reductionPercent))
                .orElseThrow();
        List<String> champions = teams.stream()
                .filter(team -> team.achievements().stream().anyMatch(achievement ->
                        achievement.type() == AchievementType.HIGHEST_REDUCTION
                                && achievement.period().equals(PERIOD)))
                .map(team -> team.team().name())
                .toList();
        assertEquals(List.of(largestReduction.team().name()), champions);
        RankedTeam mostAchievements = teams.stream()
                .max(Comparator.comparingInt(team -> team.achievements().size()))
                .orElseThrow();
        assertEquals("Team Gamma", mostAchievements.team().name());
    }

    private static RankedTeam team(Dashboard dashboard, String name) {
        return dashboard.leaderboard().teams().stream()
                .filter(team -> team.team().name().equals(name))
                .findFirst().orElseThrow();
    }

    private List<Double> totals() {
        return demoDataService.getDashboard(PERIOD).leaderboard().teams().stream()
                .map(team -> team.emissions().totalCo2Kg())
                .toList();
    }
}
