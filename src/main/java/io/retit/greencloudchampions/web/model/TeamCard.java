package io.retit.greencloudchampions.web.model;

import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.leaderboard.RankedTeam;
import io.retit.greencloudchampions.team.TeamInfo;
import io.retit.greencloudchampions.web.format.Format;
import io.retit.greencloudchampions.web.format.TeamColor;
import io.retit.greencloudchampions.web.format.Trend;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A team in the leaderboard.
 *
 * @param rank  in the {@link SortOrder#DEFAULT default order}
 * @param ranks in every order
 * @param chart null without any data
 */
public record TeamCard(
        int rank, List<Rank> ranks, String name, String icon, String color, Badges badges, Sparkline sparkline,
        String total, Reduction reduction, Share share, Providers providers, Chart chart
) {

    private static final String DEFAULT_ICON = "🌍";

    /** @param order the {@link SortOrder#key} */
    public record Rank(String order, int rank) {}

    /**
     * @param all  shown in the expanded card
     * @param top  the latest ones, shown in the collapsed card
     * @param more how many the collapsed card leaves out, with their labels as {@code moreLabels}
     */
    public record Badges(List<Badge> all, List<Badge> top, int more, String moreLabels) {

        private static final int TOP = 3;

        static Badges of(List<AwardedAchievement> achievements) {
            List<Badge> all = AchievementGroups.badges(achievements);
            List<Badge> top = all.subList(0, Math.min(all.size(), TOP));
            List<Badge> more = all.subList(top.size(), all.size());
            return new Badges(all, top, more.size(),
                    more.stream().map(Badge::label).collect(Collectors.joining(",\n")));
        }
    }

    public record Reduction(Trend trend, String text) {

        static Reduction of(Double percent) {
            return new Reduction(Trend.of(percent), Format.reduction(percent));
        }

        /** With the kg after the percent, both after the trend's arrow, e.g. "↓ 5.0% · 12 kg", unless neutral. */
        static Reduction of(Double percent, Double savedKg) {
            Reduction reduction = of(percent);
            return reduction.trend != Trend.NEUTRAL && Format.isFinite(savedKg)
                    ? new Reduction(reduction.trend, reduction.text + " · " + Format.co2(Math.abs(savedKg)))
                    : reduction;
        }
    }

    /** @param barWidth 0 to 100 */
    public record Share(String text, String preciseText, double barWidth) {

        static Share of(Double percent) {
            return new Share(Format.percent(percent), Format.percent(percent, 2),
                    Format.isFinite(percent) ? Math.min(percent, 100) : 0);
        }
    }

    public record Providers(String aws, String azure, String gcp) {

        static Providers of(Emissions emissions) {
            return new Providers(
                    Format.co2(emissions.awsCo2Kg()),
                    Format.co2(emissions.azureCo2Kg()),
                    Format.co2(emissions.gcpCo2Kg()));
        }
    }

    /** The cards in the {@link SortOrder#DEFAULT default order}. */
    public static List<TeamCard> listOf(List<RankedTeam> teams) {
        Map<SortOrder, List<RankedTeam>> sorted = new EnumMap<>(SortOrder.class);
        for (SortOrder order : SortOrder.values()) {
            sorted.put(order, order.sort(teams));
        }
        return sorted.get(SortOrder.DEFAULT).stream()
                .map(team -> {
                    Map<SortOrder, Integer> ranks = new EnumMap<>(SortOrder.class);
                    sorted.forEach((order, inOrder) -> ranks.put(order, inOrder.indexOf(team) + 1));
                    return of(team, ranks);
                })
                .toList();
    }

    /** @param ranks in every order */
    static TeamCard of(RankedTeam ranked, Map<SortOrder, Integer> ranks) {
        TeamInfo team = ranked.team();
        return new TeamCard(
                ranks.get(SortOrder.DEFAULT),
                ranks.entrySet().stream()
                        .map(rank -> new Rank(rank.getKey().key, rank.getValue()))
                        .toList(),
                team.name(),
                iconOf(team),
                TeamColor.cssColor(team.color()),
                Badges.of(ranked.achievements()),
                Sparkline.of(team.name() + " CO₂e over the last " + ranked.history().size() + " months",
                        ranked.history()),
                Format.co2(ranked.emissions().totalCo2Kg()),
                Reduction.of(ranked.reductionPercent(), ranked.savedCo2Kg()),
                Share.of(ranked.companySharePercent()),
                Providers.of(ranked.emissions()),
                Chart.of(ranked.history()));
    }

    static String iconOf(TeamInfo team) {
        return team.icon() == null || team.icon().isEmpty() ? DEFAULT_ICON : team.icon();
    }

    /** The class that highlights the first three ranks. */
    public String rankClass() {
        return rank <= 3 ? "rank-" + rank : "";
    }
}
