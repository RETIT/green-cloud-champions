package io.retit.greencloudchampions.demo;

import io.retit.greencloudchampions.achievement.Achievement;
import io.retit.greencloudchampions.achievement.AchievementService;
import io.retit.greencloudchampions.achievement.AchievementType;
import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.emissions.Reductions;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator.TeamEmissions;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator;
import io.retit.greencloudchampions.team.CloudProvider;
import io.retit.greencloudchampions.team.TeamInfo;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static io.retit.greencloudchampions.team.CloudProvider.AWS;
import static io.retit.greencloudchampions.team.CloudProvider.AZURE;
import static io.retit.greencloudchampions.team.CloudProvider.GCP;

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
     * @param regions      each provider's regions with a share and one with the rest. A provider
     *                     left out has no known regions, like providers that don't deliver regions.
     */
    private record DemoTeam(TeamInfo info, List<DemoAchievement> achievements, List<DemoRegion> regions) {}

    /** @param threshold null for types without thresholds */
    private record DemoAchievement(AchievementType type, Integer threshold, int monthsAgo) {}

    /** @param share of the team's emissions at {@code provider}, null for the rest */
    private record DemoRegion(CloudProvider provider, String code, Double share) {}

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
                    champion(11), mostSaved(11)), List.of(
                    aws("eu-central-1", 0.6), aws("eu-north-1", 0.35), rest(AWS, "global"),
                    azure("germanywestcentral", 0.7), rest(AZURE, "westeurope"),
                    gcp("europe-west3", 0.6), rest(GCP, "europe-west4"))),
            new DemoTeam(new TeamInfo(2L, "Team Beta", "#3b8ecf", "💧"), List.of(
                    champion(8), mostSaved(8)), List.of(
                    aws("us-east-1", 0.5), aws("us-west-2", 0.45), rest(AWS, "global"),
                    azure("eastus", 0.6), rest(AZURE, "westus2"),
                    gcp("us-central1", 0.7), rest(GCP, "us-east4"))),
            new DemoTeam(new TeamInfo(3L, "Team Gamma", "#e09c1a", "⚡"), List.of(
                    champion(0), mostSaved(0),
                    champion(2), mostSaved(2), personalBest(2),
                    champion(4), mostSaved(4),
                    champion(5), mostSaved(5),
                    champion(7), mostSaved(7),
                    champion(10), mostSaved(10)), List.of(
                    aws("ap-northeast-1", 0.4), aws("ap-southeast-1", 0.35), rest(AWS, "us-east-1"),
                    azure("southeastasia", 0.5), rest(AZURE, "australiaeast"))),
            new DemoTeam(new TeamInfo(4L, "Team Delta", "#8b5cf6", "🚀"), List.of(
                    champion(3), mostSaved(3),
                    champion(6), mostSaved(6),
                    champion(9), mostSaved(9)), List.of(
                    aws("eu-west-1", 0.4), aws("sa-east-1", 0.2), aws("ap-south-1", 0.2),
                    aws("us-east-2", 0.15), rest(AWS, "global"),
                    azure("northeurope", 0.5), azure("uksouth", 0.3), rest(AZURE, "brazilsouth"),
                    gcp("europe-west1", 0.5), gcp("southamerica-east1", 0.3), rest(GCP, "us-central1"))));

    public Dashboard getDashboard(String period) {
        List<String> periods = Periods.window(period, HISTORY_MONTHS);
        Map<Long, Map<String, Emissions>> emissionsByTeam = TEAMS.stream()
                .collect(Collectors.toMap(team -> team.info().id(),
                        team -> SampleEmissions.of(team.info().name()).in(periods)));
        LeaderboardCalculator calculator = new LeaderboardCalculator(period, periods, TEAMS.stream()
                .map(team -> toTeamEmissions(team, period, emissionsByTeam.get(team.info().id())))
                .toList());
        Map<Long, List<AwardedAchievement>> achievementsByTeam = TEAMS.stream()
                .collect(Collectors.toMap(team -> team.info().id(),
                        team -> toAchievements(team, period, emissionsByTeam)));
        return calculator.dashboard(achievementsByTeam);
    }

    private static TeamEmissions toTeamEmissions(DemoTeam team, String period, Map<String, Emissions> byPeriod) {
        return new TeamEmissions(team.info(), byPeriod, toRegions(team, byPeriod.get(period)));
    }

    /**
     * Each provider's emissions split by the team's shares, rounded like the stored values.
     * The region without a share gets the rest, so that they add up exactly.
     */
    private static List<Region> toRegions(DemoTeam team, Emissions emissions) {
        List<Region> regions = new ArrayList<>();
        team.regions().stream()
                .collect(Collectors.groupingBy(DemoRegion::provider))
                .forEach((provider, providerRegions) -> {
                    Map<Boolean, List<DemoRegion>> byHasShare = providerRegions.stream()
                            .collect(Collectors.partitioningBy(region -> region.share() != null));
                    List<DemoRegion> rest = byHasShare.get(false);
                    if (rest.size() != 1) {
                        throw new IllegalStateException(team.info().name()
                                + " needs exactly one region without a share at " + provider);
                    }
                    double total = emissions.co2KgOf(provider);
                    double restCo2Kg = total;
                    for (DemoRegion region : byHasShare.get(true)) {
                        double co2Kg = Emissions.roundAsStored(total * region.share());
                        regions.add(new Region(provider, region.code(), co2Kg));
                        restCo2Kg -= co2Kg;
                    }
                    regions.add(new Region(provider, rest.getFirst().code(), Emissions.roundAsStored(restCo2Kg)));
                });
        return regions;
    }

    private static DemoRegion aws(String code, double share) {
        return new DemoRegion(AWS, code, share);
    }

    private static DemoRegion azure(String code, double share) {
        return new DemoRegion(AZURE, code, share);
    }

    private static DemoRegion gcp(String code, double share) {
        return new DemoRegion(GCP, code, share);
    }

    private static DemoRegion rest(CloudProvider provider, String code) {
        return new DemoRegion(provider, code, null);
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
        List<Double> companyPreviousCo2Kg = new ArrayList<>();
        for (Map.Entry<Long, Map<String, Emissions>> team : emissionsByTeam.entrySet()) {
            if (team.getValue().containsKey(month)) {
                companyPreviousCo2Kg.add(total(team.getValue(), previous));
            }
            Double before = perDay(team.getValue(), previous);
            Double now = perDay(team.getValue(), month);
            if (before == null || now == null) {
                continue;
            }
            reductionPercent.put(team.getKey(), Reductions.percent(before, now));
            savedKg.put(team.getKey(), (before - now) * Periods.lengthInDays(month));
        }
        return switch (type) {
            case HIGHEST_REDUCTION -> {
                Predicate<Double> competes = AchievementService.highestReductionCompetitors(companyPreviousCo2Kg);
                Map<Long, Double> competing = new HashMap<>(reductionPercent);
                competing.keySet().removeIf(id -> !competes.test(total(emissionsByTeam.get(id), previous)));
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
                yield AchievementService.reaches(reduction, AchievementService.PERSONAL_BEST_MIN_PERCENT);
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
    private static Double total(Map<String, Emissions> emissions, String period) {
        Emissions inPeriod = emissions.get(period);
        return inPeriod != null ? inPeriod.totalCo2Kg() : null;
    }

    /** Null without data. */
    private static Double perDay(Map<String, Emissions> emissions, String period) {
        Double total = total(emissions, period);
        return total != null ? total / Periods.lengthInDays(period) : null;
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
