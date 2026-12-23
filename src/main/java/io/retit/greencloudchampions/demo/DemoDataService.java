package io.retit.greencloudchampions.demo;

import io.retit.greencloudchampions.achievement.Achievement;
import io.retit.greencloudchampions.achievement.AchievementRules;
import io.retit.greencloudchampions.achievement.AchievementRules.Award;
import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator.TeamEmissions;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator;
import io.retit.greencloudchampions.team.CloudProvider;
import io.retit.greencloudchampions.team.TeamInfo;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static io.retit.greencloudchampions.team.CloudProvider.AWS;
import static io.retit.greencloudchampions.team.CloudProvider.AZURE;
import static io.retit.greencloudchampions.team.CloudProvider.GCP;

/** Made-up teams, always the same for a period and independent of the database. */
@ApplicationScoped
public class DemoDataService {

    private static final int HISTORY_MONTHS = 13;

    /**
     * @param emissions chosen so that every team has a different rank in each
     *                  {@code SortOrder} of the leaderboard
     * @param regions   each provider's regions with a share and one with the rest. A provider
     *                  left out has no known regions, like providers that don't deliver regions.
     */
    private record DemoTeam(TeamInfo info, SampleEmissions emissions, List<DemoRegion> regions) {}

    /** @param share of the team's emissions at {@code provider}, null for the rest */
    private record DemoRegion(CloudProvider provider, String code, Double share) {}

    private static final List<DemoTeam> TEAMS = List.of(
            new DemoTeam(new TeamInfo(1L, "Team Alpha", "#75b729", "🌱"),
                    new SampleEmissions(38.4, 22.9, 12.9, 0.017, 4.51), List.of(
                    aws("eu-central-1", 0.6), aws("eu-north-1", 0.35), rest(AWS, "global"),
                    azure("germanywestcentral", 0.7), rest(AZURE, "westeurope"),
                    gcp("europe-west3", 0.6), rest(GCP, "europe-west4"))),
            new DemoTeam(new TeamInfo(2L, "Team Beta", "#3b8ecf", "💧"),
                    new SampleEmissions(52.3, 118.7, 17.6, 0.005, 3.59), List.of(
                    aws("us-east-1", 0.5), aws("us-west-2", 0.45), rest(AWS, "global"),
                    azure("eastus", 0.6), rest(AZURE, "westus2"),
                    gcp("us-central1", 0.7), rest(GCP, "us-east4"))),
            new DemoTeam(new TeamInfo(3L, "Team Gamma", "#e09c1a", "⚡"),
                    new SampleEmissions(236.2, 139.8, 45.5, 0.04, 2.48), List.of(
                    aws("ap-northeast-1", 0.4), aws("ap-southeast-1", 0.35), rest(AWS, "us-east-1"),
                    azure("southeastasia", 0.5), rest(AZURE, "australiaeast"))),
            new DemoTeam(new TeamInfo(4L, "Team Delta", "#8b5cf6", "🚀"),
                    new SampleEmissions(312.6, 184.3, 286.5, 0.014, 2.5), List.of(
                    aws("eu-west-1", 0.4), aws("sa-east-1", 0.2), aws("ap-south-1", 0.2),
                    aws("us-east-2", 0.15), rest(AWS, "global"),
                    azure("northeurope", 0.5), azure("uksouth", 0.3), rest(AZURE, "brazilsouth"),
                    gcp("europe-west1", 0.5), gcp("southamerica-east1", 0.3), rest(GCP, "us-central1"))));

    public Dashboard getDashboard(String period) {
        List<String> periods = Periods.window(period, HISTORY_MONTHS);
        Map<Long, Map<String, Emissions>> emissionsByTeam = TEAMS.stream()
                .collect(Collectors.toMap(team -> team.info().id(),
                        team -> team.emissions().in(periods)));
        LeaderboardCalculator calculator = new LeaderboardCalculator(period, periods, TEAMS.stream()
                .map(team -> toTeamEmissions(team, period, emissionsByTeam.get(team.info().id())))
                .toList());
        return calculator.dashboard(toAchievements(periods, emissionsByTeam));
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

    /**
     * Evaluated month by month, like the stored data.
     *
     * @param periods oldest first
     * @return by team ID, latest first
     */
    private static Map<Long, List<AwardedAchievement>> toAchievements(
            List<String> periods, Map<Long, Map<String, Emissions>> emissionsByTeam) {
        List<Award> awards = new ArrayList<>();
        for (String period : periods) {
            awards.addAll(AchievementRules.evaluate(period, emissionsByTeam, awards));
        }
        return awards.reversed().stream()
                .collect(Collectors.groupingBy(Award::teamId,
                        Collectors.mapping(award -> AwardedAchievement.of(Achievement.of(award)),
                                Collectors.toList())));
    }
}
