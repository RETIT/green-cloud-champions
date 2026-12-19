package io.retit.greencloudchampions.web.model;

import io.retit.greencloudchampions.leaderboard.RankedTeam;

import java.util.Comparator;
import java.util.List;

/**
 * The orders the leaderboard can be sorted in, best first. The page sorts its cards on the
 * client, by the rank each card has in every order.
 */
public enum SortOrder {

    /** Ties by the lowest total. */
    REDUCTION("reduction", "Biggest reduction",
            Comparator.comparing(RankedTeam::reductionPercent, Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparingInt(RankedTeam::rank)),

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
}
