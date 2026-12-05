package io.retit.greencloudchampions.demo;

import io.retit.greencloudchampions.achievement.Achievement;
import io.retit.greencloudchampions.achievement.AchievementService;
import io.retit.greencloudchampions.achievement.AchievementType;
import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.emissions.Reductions;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator.TeamEmissions;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator;
import io.retit.greencloudchampions.team.TeamInfo;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Made-up teams, always the same for a period and independent of the database. */
@ApplicationScoped
public class DemoDataService {

    private static final int HISTORY_MONTHS = 13;

    /**
     * @param achievements latest first. Candidates, of which a dashboard shows those that
     *                     the rules of {@code AchievementService} grant for the
     *                     {@link SampleEmissions} in their month, see {@link #isEarned}.
     *                     As the rules compare daily averages, the length of the months
     *                     can tip the result, so each candidate is earned for at least 11
     *                     of the 12 calendar months as the period, but not necessarily
     *                     for all. Awards earned only for few periods are not candidates,
     *                     although the rules grant them: e.g. for 2026-07, Team Delta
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
        Map<Long, Map<String, Emissions>> emissionsByTeam = TEAMS.stream()
                .collect(Collectors.toMap(team -> team.info().id(),
                        team -> SampleEmissions.of(team.info().name()).in(periods)));
        LeaderboardCalculator calculator = new LeaderboardCalculator(period, periods, TEAMS.stream()
                .map(team -> new TeamEmissions(team.info(), emissionsByTeam.get(team.info().id())))
                .toList());
        Map<Long, List<AwardedAchievement>> achievementsByTeam = TEAMS.stream()
                .collect(Collectors.toMap(team -> team.info().id(),
                        team -> toAchievements(team, period, emissionsByTeam)));
        return new Dashboard(calculator.summary(), calculator.leaderboard(achievementsByTeam));
    }

    /** Those of the team's achievements that the emissions earn in their month. */
    private static List<AwardedAchievement> toAchievements(DemoTeam team, String period,
                                                           Map<Long, Map<String, Emissions>> emissionsByTeam) {
        return team.achievements().stream()
                .filter(achievement -> isEarned(achievement.type(), team.info().id(),
                        monthOf(achievement, period), emissionsByTeam))
                .map(achievement -> award(achievement, period))
                .toList();
    }

    private static String monthOf(DemoAchievement achievement, String period) {
        return Periods.toYearMonth(period).minusMonths(achievement.monthsAgo()).toString();
    }

    /**
     * Whether the rules of {@code AchievementService} grant {@code type} to the team for
     * {@code month}, using only the history up to {@code month}. Package-private for tests
     * with other data than the sample emissions.
     *
     * @param emissionsByTeam by team ID, then by period
     */
    static boolean isEarned(AchievementType type, Long teamId, String month,
                                    Map<Long, Map<String, Emissions>> emissionsByTeam) {
        String previous = Periods.previous(month);
        Map<Long, Double> reductionPercent = new HashMap<>();
        Map<Long, Double> savedKg = new HashMap<>();
        double companyPreviousPerDay = 0;
        for (Map.Entry<Long, Map<String, Emissions>> team : emissionsByTeam.entrySet()) {
            Double before = perDay(team.getValue(), previous);
            Double now = perDay(team.getValue(), month);
            if (before == null || now == null) {
                continue;
            }
            companyPreviousPerDay += before;
            reductionPercent.put(team.getKey(), Reductions.percent(before, now));
            savedKg.put(team.getKey(), (before - now) * Periods.lengthInDays(month));
        }
        return switch (type) {
            case HIGHEST_REDUCTION -> {
                double minPerDay = companyPreviousPerDay
                        * AchievementService.HIGHEST_REDUCTION_MIN_SHARE_PERCENT / 100.0;
                Map<Long, Double> competing = new HashMap<>(reductionPercent);
                competing.keySet().removeIf(id -> perDay(emissionsByTeam.get(id), previous) < minPerDay);
                yield isLargestPositive(teamId, competing);
            }
            case MOST_CO2_SAVED -> isLargestPositive(teamId, savedKg);
            case PERSONAL_BEST -> {
                Map<String, Emissions> emissions = emissionsByTeam.get(teamId);
                List<Double> earlier = emissions.keySet().stream()
                        .filter(p -> p.compareTo(month) < 0)
                        .map(p -> perDay(emissions, p))
                        .filter(Objects::nonNull)
                        .toList();
                Double reduction = earlier.size() < AchievementService.PERSONAL_BEST_MIN_EARLIER_MONTHS
                        ? null
                        : Reductions.percent(Collections.min(earlier), perDay(emissions, month));
                yield reduction != null && reduction >= AchievementService.PERSONAL_BEST_MIN_PERCENT;
            }
            default -> throw new IllegalArgumentException("Demo achievements of type " + type + " are not checked");
        };
    }

    /** Whether the team has the largest of {@code values}, and it is positive. */
    private static boolean isLargestPositive(Long teamId, Map<Long, Double> values) {
        Double value = values.get(teamId);
        return value != null && value > 0
                && values.values().stream().allMatch(other -> other <= value);
    }

    /** Null without data. */
    private static Double perDay(Map<String, Emissions> emissions, String period) {
        Emissions inPeriod = emissions.get(period);
        return inPeriod != null && inPeriod.totalCo2Kg() != null
                ? inPeriod.totalCo2Kg() / Periods.lengthInDays(period)
                : null;
    }

    private static AwardedAchievement award(DemoAchievement demo, String period) {
        Achievement achievement = new Achievement();
        achievement.type = demo.type();
        achievement.title = demo.type().title;
        achievement.badgeIcon = demo.type().badgeIcon;
        achievement.period = monthOf(demo, period);
        achievement.threshold = demo.threshold();
        return AwardedAchievement.of(achievement);
    }
}
