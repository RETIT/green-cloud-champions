package io.retit.greencloudchampions.web.model;

import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion;
import io.retit.greencloudchampions.leaderboard.CompanySummary;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.RankedTeam;
import io.retit.greencloudchampions.region.RegionCatalog;
import io.retit.greencloudchampions.team.CloudProvider;
import io.retit.greencloudchampions.team.TeamInfo;
import io.retit.greencloudchampions.web.format.Format;
import io.retit.greencloudchampions.web.model.EmissionsByLocation.LocationEmissions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * An entry of the team list next to the map: all teams together, or one team.
 *
 * @param teamId    null for all teams, like the rank
 * @param providers those with data
 * @param breakdown the locations, largest first, then the global emissions and those without
 *                  a known region
 * @param hasData   whether there is data for the period
 */
public record TeamListEntry(
        Long teamId, Integer rank, String rankClass, String name, String icon, String total,
        TeamCard.Reduction reduction, List<ProviderTotal> providers, List<LocationGroup> breakdown, boolean hasData
) {

    static final String ALL_TEAMS = "All teams";
    private static final String ALL_TEAMS_ICON = "🏢";
    private static final String GLOBAL_LABEL = "Global (not region-specific)";
    private static final String UNKNOWN_LABEL = "Region unknown";

    public record ProviderTotal(String name, String total) {}

    /**
     * A location on the map with its regions, or the global emissions or those without a
     * known region with their providers.
     *
     * @param location the location's ID, null for the emissions without a location
     * @param regions  largest first
     */
    public record LocationGroup(String location, String name, String total, List<RegionRow> regions) {}

    /**
     * @param code  as the provider delivers it, e.g. eu-central-1, null without a location
     * @param total null in a group's only row, as it would repeat the group's total
     */
    public record RegionRow(String provider, String code, String total) {}

    public static List<TeamListEntry> listOf(Dashboard dashboard, RegionCatalog catalog) {
        List<TeamListEntry> entries = new ArrayList<>();
        entries.add(ofAllTeams(dashboard, catalog));
        dashboard.leaderboard().teams().stream()
                .map(team -> of(team, catalog))
                .forEach(entries::add);
        return entries;
    }

    static TeamListEntry ofAllTeams(Dashboard dashboard, RegionCatalog catalog) {
        CompanySummary summary = dashboard.summary();
        List<Emissions> emissions = dashboard.leaderboard().teams().stream()
                .map(RankedTeam::emissions)
                .toList();
        boolean hasData = emissions.stream().anyMatch(team -> team.totalCo2Kg() != null);
        return new TeamListEntry(null, null, "", ALL_TEAMS, ALL_TEAMS_ICON,
                Format.co2(hasData ? summary.totalCo2Kg() : null),
                TeamCard.Reduction.of(summary.reductionPercent()),
                providersOf(emissions),
                breakdownOf(summary.regions(), catalog),
                hasData);
    }

    static TeamListEntry of(RankedTeam ranked, RegionCatalog catalog) {
        TeamInfo team = ranked.team();
        return new TeamListEntry(team.id(), ranked.rank(), TeamCard.rankClass(ranked.rank()),
                team.name(), TeamCard.iconOf(team),
                Format.co2(ranked.emissions().totalCo2Kg()),
                TeamCard.Reduction.of(ranked.reductionPercent()),
                providersOf(List.of(ranked.emissions())),
                breakdownOf(ranked.regions(), catalog),
                ranked.emissions().totalCo2Kg() != null);
    }

    /** The key of what the map shows for this entry, see {@link MapView#selections()}. */
    public String selection() {
        return MapView.selectionOf(teamId);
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

    private static List<LocationGroup> breakdownOf(EmissionsByRegion regions, RegionCatalog catalog) {
        EmissionsByLocation emissions = EmissionsByLocation.of(regions, catalog);
        List<LocationGroup> groups = new ArrayList<>();
        for (LocationEmissions location : emissions.locations()) {
            boolean several = location.regions().size() > 1;
            groups.add(new LocationGroup(location.location().id(), location.location().name(),
                    Format.co2(location.co2Kg()),
                    location.regions().stream()
                            .map(region -> new RegionRow(name(region.provider()), region.code(),
                                    several ? Format.co2(region.co2Kg()) : null))
                            .toList()));
        }
        addGroupWithoutLocation(groups, GLOBAL_LABEL, emissions.globalCo2Kg());
        addGroupWithoutLocation(groups, UNKNOWN_LABEL, emissions.unknownCo2Kg());
        return groups;
    }

    private static void addGroupWithoutLocation(List<LocationGroup> groups, String name,
                                                Map<CloudProvider, Double> co2KgByProvider) {
        if (co2KgByProvider.isEmpty()) {
            return;
        }
        boolean several = co2KgByProvider.size() > 1;
        groups.add(new LocationGroup(null, name,
                Format.co2(co2KgByProvider.values().stream().mapToDouble(Double::doubleValue).sum()),
                co2KgByProvider.entrySet().stream()
                        .sorted(Map.Entry.comparingByValue(Comparator.reverseOrder()))
                        .map(entry -> new RegionRow(name(entry.getKey()), null,
                                several ? Format.co2(entry.getValue()) : null))
                        .toList()));
    }

    static String name(CloudProvider provider) {
        return switch (provider) {
            case AWS -> "AWS";
            case AZURE -> "Azure";
            case GCP -> "GCP";
        };
    }
}
