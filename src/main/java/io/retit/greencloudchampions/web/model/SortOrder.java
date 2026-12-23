package io.retit.greencloudchampions.web.model;

import io.retit.greencloudchampions.emissions.Reductions;
import io.retit.greencloudchampions.leaderboard.RankedTeam;

import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/**
 * The orders the leaderboard can be sorted in, best first. The page sorts its cards on the
 * client, by the rank each card has in every order.
 */
public enum SortOrder {

    /** Of all teams, also those too small to compete for the Reduction Champion. */
    REDUCTION("reduction", "Biggest reduction", largestFirst(RankedTeam::reductionPercent)),

    /** Unlike {@link #REDUCTION}, favors large teams. */
    SAVED("saved", "Most CO₂e saved", largestFirst(RankedTeam::savedCo2Kg)),

    /** As ranked by the {@link io.retit.greencloudchampions.leaderboard.LeaderboardCalculator}. */
    TOTAL("total", "Lowest CO₂e total", Comparator.comparingInt(RankedTeam::rank));

    /** The order the cards are rendered in. */
    public static final SortOrder DEFAULT = REDUCTION;

    /** In the page, e.g. in the cards' {@code data-rank-<key>} attributes. */
    public final String key;
    public final String label;
    private final Comparator<RankedTeam> comparator;

    SortOrder(String key, String label, Comparator<RankedTeam> comparator) {
        this.key = key;
        this.label = label;
        this.comparator = comparator;
    }

    public boolean isDefault() {
        return this == DEFAULT;
    }

    List<RankedTeam> sort(List<RankedTeam> teams) {
        return teams.stream().sorted(comparator).toList();
    }

    /** Teams without a value last, ties by the lowest total. */
    private static Comparator<RankedTeam> largestFirst(Function<RankedTeam, Double> value) {
        return Comparator.comparing(value, Comparator.nullsLast(Reductions.ORDER.reversed()))
                .thenComparingInt(RankedTeam::rank);
    }
}
