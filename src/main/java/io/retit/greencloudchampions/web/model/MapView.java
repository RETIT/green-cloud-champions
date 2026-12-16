package io.retit.greencloudchampions.web.model;

import io.retit.greencloudchampions.emissions.EmissionsByRegion;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.leaderboard.CompanySummary;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.RankedTeam;
import io.retit.greencloudchampions.region.BaseMap;
import io.retit.greencloudchampions.region.Location;
import io.retit.greencloudchampions.region.RegionCatalog;
import io.retit.greencloudchampions.team.CloudProvider;
import io.retit.greencloudchampions.web.format.Format;
import io.retit.greencloudchampions.web.format.Json;
import io.retit.greencloudchampions.web.model.TeamListEntry.ProviderTotal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The world map, with a dot for each location with emissions. A dot's area is proportional
 * to the location's share of the selection's total, which includes the emissions without a
 * location. The server draws the dots of all teams; the script resizes them for the team
 * selected in the list.
 *
 * @param viewBox    of the {@link BaseMap}
 * @param land       the {@link BaseMap}'s path
 * @param dots       of all teams, largest first, so that smaller dots are drawn on top
 * @param notShown   see {@link Selection}, of all teams
 * @param legend     reference sizes, the same for every selection
 * @param selections as JSON for the script: a {@link Selection} for all teams and for each
 *                   team, by {@link TeamListEntry#selection()}
 * @param note       why the map has no dots although there are emissions, null otherwise
 */
public record MapView(
        String viewBox, String land, List<Dot> dots, String caption, String notShown,
        List<LegendSize> legend, String selections, String note
) {

    static final double MIN_RADIUS = 3;
    /** At a share of 100%. */
    static final double MAX_RADIUS = 25;

    private static final String ALL_TEAMS_KEY = "all";
    private static final List<Double> LEGEND_SHARES = List.of(0.1, 0.5, 1.0);

    /**
     * A location as drawn for all teams.
     *
     * @param location the ID, which links the dot to the selections and to the team list's rows
     * @param regions  the codes of the location's regions with emissions in the period,
     *                 comma-separated
     */
    public record Dot(String location, String name, String regions, double x, double y, double r) {}

    /** @param widthPercent the diameter, as a percentage of the map's width */
    public record LegendSize(String label, double widthPercent) {}

    /**
     * What the map shows for an entry of the team list.
     *
     * @param notShown how much of the emissions has no location and why, null if all have one
     * @param dots     by location ID, largest first, without the locations without emissions
     */
    public record Selection(String caption, String notShown, Map<String, DotValues> dots) {}

    /**
     * @param regions   the codes of the location's regions with emissions in the selection,
     *                  comma-separated
     * @param share     of the selection's total
     * @param providers the location's emissions by provider
     */
    public record DotValues(double r, String regions, String co2, String share, List<ProviderTotal> providers) {}

    /** The regions of a location with emissions in the period. */
    private record LocationEmissions(Location location, List<Region> regions) {

        private static final Comparator<LocationEmissions> LARGEST_FIRST =
                Comparator.comparingDouble(LocationEmissions::co2Kg).reversed()
                        .thenComparing(emissions -> emissions.location().id());

        double co2Kg() {
            return regions.stream().mapToDouble(Region::co2Kg).sum();
        }

        Map<CloudProvider, Double> co2KgByProvider() {
            Map<CloudProvider, Double> byProvider = new EnumMap<>(CloudProvider.class);
            regions.forEach(region -> byProvider.merge(region.provider(), region.co2Kg(), Double::sum));
            return byProvider;
        }

        String codes() {
            return regions.stream()
                    .sorted(Comparator.comparing(Region::provider).thenComparing(Region::code))
                    .map(Region::code)
                    .collect(Collectors.joining(", "));
        }
    }

    public static MapView of(Dashboard dashboard, RegionCatalog catalog) {
        BaseMap baseMap = catalog.baseMap();
        CompanySummary summary = dashboard.summary();
        List<LocationEmissions> allTeams = byLocation(summary.regions(), catalog);
        Selection allTeamsSelection = selection(TeamListEntry.ALL_TEAMS, summary.totalCo2Kg(),
                summary.regions(), catalog);

        Map<String, Selection> selections = new LinkedHashMap<>();
        selections.put(ALL_TEAMS_KEY, allTeamsSelection);
        for (RankedTeam team : dashboard.leaderboard().teams()) {
            selections.put(selectionOf(team.team().id()), selection(team.team().name(),
                    team.emissions().totalCo2Kg(), team.regions(), catalog));
        }

        List<Dot> dots = allTeams.stream()
                .filter(emissions -> allTeamsSelection.dots().containsKey(emissions.location().id()))
                .map(emissions -> dot(emissions, allTeamsSelection.dots().get(emissions.location().id()).r()))
                .toList();
        return new MapView(baseMap.viewBox(), baseMap.land(), dots, TeamListEntry.ALL_TEAMS,
                allTeamsSelection.notShown(), legend(baseMap), Json.write(selections), noteOf(summary));
    }

    /**
     * The key in {@link #selections}. The same in every period, as the script keeps the
     * selected team when the period changes.
     *
     * @param teamId null for all teams
     */
    static String selectionOf(Long teamId) {
        return teamId == null ? ALL_TEAMS_KEY : teamId.toString();
    }

    /**
     * Grows with the square root of the share, so that the dot's area is proportional to
     * it, but is at least {@link #MIN_RADIUS}, so that small shares can still be seen.
     *
     * @param share 0 to 1
     */
    static double radius(double share) {
        double r = MAX_RADIUS * Math.sqrt(Math.clamp(share, 0, 1));
        return Format.round(Math.max(MIN_RADIUS, r), 2).doubleValue();
    }

    /** Largest first, without the global emissions and the regions missing from the catalog. */
    private static List<LocationEmissions> byLocation(EmissionsByRegion emissions, RegionCatalog catalog) {
        Map<Location, List<Region>> regionsByLocation = new LinkedHashMap<>();
        for (Region region : emissions.regions()) {
            catalog.locationOf(region.provider(), region.code()).ifPresent(location ->
                    regionsByLocation.computeIfAbsent(location, l -> new ArrayList<>()).add(region));
        }
        return regionsByLocation.entrySet().stream()
                .map(entry -> new LocationEmissions(entry.getKey(), entry.getValue()))
                .sorted(LocationEmissions.LARGEST_FIRST)
                .toList();
    }

    private static Selection selection(String caption, Double totalCo2Kg, EmissionsByRegion regions,
                                       RegionCatalog catalog) {
        if (totalCo2Kg == null || totalCo2Kg <= 0) {
            return new Selection(caption, null, Map.of());
        }
        Map<String, DotValues> dots = new LinkedHashMap<>();
        for (LocationEmissions emissions : byLocation(regions, catalog)) {
            double share = emissions.co2Kg() / totalCo2Kg;
            dots.put(emissions.location().id(), new DotValues(radius(share), emissions.codes(),
                    Format.co2(emissions.co2Kg()), Format.share(share * 100), providersOf(emissions)));
        }
        return new Selection(caption, notShown(totalCo2Kg, regions, catalog), dots);
    }

    private static String notShown(double totalCo2Kg, EmissionsByRegion emissions, RegionCatalog catalog) {
        double global = 0;
        double unknown = emissions.unknownCo2Kg().values().stream().mapToDouble(Double::doubleValue).sum();
        for (Region region : emissions.regions()) {
            if (region.isGlobal()) {
                global += region.co2Kg();
            } else if (catalog.locationOf(region.provider(), region.code()).isEmpty()) {
                unknown += region.co2Kg();
            }
        }
        double co2Kg = global + unknown;
        if (co2Kg <= 0) {
            return null;
        }
        String reason = unknown <= 0 ? "global" : global <= 0 ? "region unknown" : "global or region unknown";
        return Format.co2(co2Kg) + " (" + Format.share(co2Kg / totalCo2Kg * 100) + ") not shown: " + reason;
    }

    private static List<ProviderTotal> providersOf(LocationEmissions emissions) {
        return emissions.co2KgByProvider().entrySet().stream()
                .map(entry -> new ProviderTotal(TeamListEntry.name(entry.getKey()), Format.co2(entry.getValue())))
                .toList();
    }

    private static Dot dot(LocationEmissions emissions, double r) {
        Location location = emissions.location();
        return new Dot(location.id(), location.name(), emissions.codes(),
                Format.round(location.position().x(), 1).doubleValue(),
                Format.round(location.position().y(), 1).doubleValue(),
                r);
    }

    private static List<LegendSize> legend(BaseMap baseMap) {
        return LEGEND_SHARES.stream()
                .map(share -> new LegendSize(Format.percent(share * 100, 0),
                        Format.round(2 * radius(share) / baseMap.width() * 100, 3).doubleValue()))
                .toList();
    }

    private static String noteOf(CompanySummary summary) {
        return summary.totalCo2Kg() > 0 && !summary.hasRegionData()
                ? "There is no regional data for " + Format.period(summary.period())
                + ", so all of its emissions count as “Region unknown”."
                : null;
    }
}
