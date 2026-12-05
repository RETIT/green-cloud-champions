package io.retit.greencloudchampions.demo;

import io.retit.greencloudchampions.achievement.Achievement;
import io.retit.greencloudchampions.achievement.AchievementType;
import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator.TeamEmissions;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator;
import io.retit.greencloudchampions.team.TeamInfo;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Made-up teams, always the same for a period and independent of the database. */
@ApplicationScoped
public class DemoDataService {

    private static final int HISTORY_MONTHS = 13;

    /**
     * @param achievements latest first. Not derived from the emissions, but those that the
     *                     rules of {@code AchievementService} grant for the
     *                     {@link SampleEmissions} of the team in at least 11 of the 12
     *                     calendar months as the period. As the rules compare daily
     *                     averages, the length of the months can tip the result. Awards
     *                     that depend on the calendar months are omitted, although the
     *                     rules grant them for some periods: e.g. for 2026-07, Team Delta
     *                     earns a three-month Green Streak for 2026-05, and further
     *                     Personal Bests occur for Gamma and Delta. Within the 13 months of
     *                     history, no team qualifies for Big Saver, and none can qualify
     *                     for Annual Improver, which needs two full calendar years.
     */
    private record DemoTeam(TeamInfo info, List<DemoAchievement> achievements) {}

    /** @param threshold null for types without thresholds */
    private record DemoAchievement(AchievementType type, Integer threshold, int monthsAgo) {}

    private static DemoAchievement champion(int monthsAgo) {
        return new DemoAchievement(AchievementType.HIGHEST_REDUCTION, null, monthsAgo);
    }

    private static DemoAchievement mostSaved(int monthsAgo) {
        return new DemoAchievement(AchievementType.MOST_CO2_SAVED, null, monthsAgo);
    }

    private static DemoAchievement personalBest(int monthsAgo) {
        return new DemoAchievement(AchievementType.PERSONAL_BEST, null, monthsAgo);
    }

    private static final List<DemoTeam> TEAMS = List.of(
            new DemoTeam(new TeamInfo(1L, "Team Alpha", "#75b729", "🌱"), List.of(
                    champion(11), mostSaved(11))),
            new DemoTeam(new TeamInfo(2L, "Team Beta", "#3b8ecf", "💧"), List.of(
                    champion(8), mostSaved(8))),
            new DemoTeam(new TeamInfo(3L, "Team Gamma", "#e09c1a", "⚡"), List.of(
                    champion(0), mostSaved(0),
                    champion(2), mostSaved(2), personalBest(2),
                    champion(4), mostSaved(4),
                    champion(5), mostSaved(5),
                    champion(7), mostSaved(7),
                    champion(10), mostSaved(10))),
            new DemoTeam(new TeamInfo(4L, "Team Delta", "#8b5cf6", "🚀"), List.of(
                    champion(3), mostSaved(3),
                    champion(6), mostSaved(6),
                    champion(9), mostSaved(9))));

    public Dashboard getDashboard(String period) {
        List<String> periods = Periods.window(period, HISTORY_MONTHS);
        LeaderboardCalculator calculator = new LeaderboardCalculator(period, periods, TEAMS.stream()
                .map(team -> toTeamEmissions(team, periods))
                .toList());
        Map<Long, List<AwardedAchievement>> achievementsByTeam = TEAMS.stream()
                .collect(Collectors.toMap(team -> team.info().id(), team -> toAchievements(team, period)));
        return new Dashboard(calculator.summary(), calculator.leaderboard(achievementsByTeam));
    }

    private static TeamEmissions toTeamEmissions(DemoTeam team, List<String> periods) {
        return new TeamEmissions(team.info(),
                SampleEmissions.of(team.info().name()).in(periods));
    }

    private static List<AwardedAchievement> toAchievements(DemoTeam team, String period) {
        return team.achievements().stream()
                .map(achievement -> award(achievement, period))
                .toList();
    }

    private static AwardedAchievement award(DemoAchievement demo, String period) {
        Achievement achievement = new Achievement();
        achievement.type = demo.type();
        achievement.title = demo.type().title;
        achievement.badgeIcon = demo.type().badgeIcon;
        achievement.period = Periods.toYearMonth(period).minusMonths(demo.monthsAgo()).toString();
        achievement.threshold = demo.threshold();
        return AwardedAchievement.of(achievement);
    }
}
