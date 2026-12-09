package io.retit.greencloudchampions.web.model;

import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.leaderboard.CompanySummary;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.RankedTeam;
import io.retit.greencloudchampions.team.CloudProvider;
import io.retit.greencloudchampions.team.TeamInfo;
import io.retit.greencloudchampions.web.format.Format;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * An entry of the team list next to the map: all teams together, or one team.
 *
 * @param rank      null for all teams
 * @param providers those with data
 * @param regions   the breakdown: the regions, largest first, then the global emissions and
 *                  those without a known region
 * @param hasData   whether there is data for the period
 */
public record TeamListEntry(
        Integer rank, String rankClass, String name, String icon, String total, TeamCard.Reduction reduction,
        List<ProviderTotal> providers, List<RegionRow> regions, boolean hasData
) {

    private static final String ALL_TEAMS_ICON = "🏢";
    private static final String GLOBAL_LABEL = "Global (not region-specific)";
    private static final String UNKNOWN_LABEL = "Region unknown";

    public record ProviderTotal(String name, String total) {}

    /**
     * A row of the breakdown by region.
     *
     * @param code      as the provider delivers it, e.g. eu-central-1. Null in the rows of the
     *                  global emissions and of those without a known region, which have a
     *                  {@code label} instead.
     * @param providers e.g. "AWS" or "Azure, GCP"
     */
    public record RegionRow(String code, String label, String providers, String total) {}

    public static List<TeamListEntry> listOf(Dashboard dashboard) {
        List<TeamListEntry> entries = new ArrayList<>();
        entries.add(ofAllTeams(dashboard));
        dashboard.leaderboard().teams().stream()
                .map(TeamListEntry::of)
                .forEach(entries::add);
        return entries;
    }

    static TeamListEntry ofAllTeams(Dashboard dashboard) {
        CompanySummary summary = dashboard.summary();
        List<Emissions> emissions = dashboard.leaderboard().teams().stream()
                .map(RankedTeam::emissions)
                .toList();
        boolean hasData = emissions.stream().anyMatch(team -> team.totalCo2Kg() != null);
        return new TeamListEntry(null, "", "All teams", ALL_TEAMS_ICON,
                Format.co2(hasData ? summary.totalCo2Kg() : null),
                TeamCard.Reduction.of(summary.reductionPercent()),
                providersOf(emissions),
                rowsOf(summary.regions()),
                hasData);
    }

    static TeamListEntry of(RankedTeam ranked) {
        TeamInfo team = ranked.team();
        return new TeamListEntry(ranked.rank(), TeamCard.rankClass(ranked.rank()),
                team.name(), TeamCard.iconOf(team),
                Format.co2(ranked.emissions().totalCo2Kg()),
                TeamCard.Reduction.of(ranked.reductionPercent()),
                providersOf(List.of(ranked.emissions())),
                rowsOf(ranked.regions()),
                ranked.emissions().totalCo2Kg() != null);
    }

    /** Whether the entry is open when the page is loaded, only that of all teams. */
    public boolean open() {
        return rank == null;
    }

    private static List<ProviderTotal> providersOf(List<Emissions> emissions) {
        List<ProviderTotal> totals = new ArrayList<>();
        for (CloudProvider provider : CloudProvider.values()) {
            List<Double> values = emissions.stream()
                    .map(e -> e.co2KgOf(provider))
                    .filter(Objects::nonNull)
                    .toList();
            if (!values.isEmpty()) {
                totals.add(new ProviderTotal(name(provider),
                        Format.co2(values.stream().mapToDouble(Double::doubleValue).sum())));
            }
        }
        return totals;
    }

    private static List<RegionRow> rowsOf(EmissionsByRegion emissions) {
        List<RegionRow> rows = new ArrayList<>();
        Map<CloudProvider, Double> global = new EnumMap<>(CloudProvider.class);
        for (Region region : emissions.regions()) {
            if (region.isGlobal()) {
                global.merge(region.provider(), region.co2Kg(), Double::sum);
            } else {
                rows.add(new RegionRow(region.code(), null, name(region.provider()), Format.co2(region.co2Kg())));
            }
        }
        addSumRow(rows, GLOBAL_LABEL, global);
        addSumRow(rows, UNKNOWN_LABEL, emissions.unknownCo2Kg());
        return rows;
    }

    /** @param co2KgByProvider in the order of {@link CloudProvider} */
    private static void addSumRow(List<RegionRow> rows, String label, Map<CloudProvider, Double> co2KgByProvider) {
        if (co2KgByProvider.isEmpty()) {
            return;
        }
        rows.add(new RegionRow(null, label,
                co2KgByProvider.keySet().stream().map(TeamListEntry::name).collect(Collectors.joining(", ")),
                Format.co2(co2KgByProvider.values().stream().mapToDouble(Double::doubleValue).sum())));
    }

    private static String name(CloudProvider provider) {
        return switch (provider) {
            case AWS -> "AWS";
            case AZURE -> "Azure";
            case GCP -> "GCP";
        };
    }
}
