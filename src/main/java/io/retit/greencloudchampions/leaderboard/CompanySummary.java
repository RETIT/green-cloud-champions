package io.retit.greencloudchampions.leaderboard;

import io.retit.greencloudchampions.emissions.EmissionsByRegion;

import java.util.List;

/**
 * Company-wide emissions in {@code period}.
 *
 * @param previousTotalCo2Kg only of the teams with data for {@code period}, so the comparison
 *                           is like for like; null without any
 * @param reductionPercent   vs. the previous period, based on daily averages; positive = reduction
 * @param history            up to and including {@code period}, oldest first
 */
public record CompanySummary(
        String period, double totalCo2Kg, EmissionsByRegion regions,
        Double previousTotalCo2Kg, Double reductionPercent,
        int teamCount, List<HistoryPoint> history
) {

    /**
     * Whether any emissions of the period have a region. Not the case for periods last
     * synced before the regions were, or with data only from providers without regions.
     */
    public boolean hasRegionData() {
        return !regions.regions().isEmpty();
    }
}
