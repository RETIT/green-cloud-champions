package io.retit.greencloudchampions.web.model;

import io.retit.greencloudchampions.emissions.EmissionsByRegion;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.region.Location;
import io.retit.greencloudchampions.region.RegionCatalog;
import io.retit.greencloudchampions.team.CloudProvider;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Emissions in one period by location on the map.
 *
 * @param locations    largest first
 * @param globalCo2Kg  by provider, the emissions that aren't specific to a region
 * @param unknownCo2Kg by provider, the emissions without a known region, which include the
 *                     regions missing from the {@link RegionCatalog}
 */
record EmissionsByLocation(
        List<LocationEmissions> locations,
        Map<CloudProvider, Double> globalCo2Kg, Map<CloudProvider, Double> unknownCo2Kg
) {

    /** @param regions those of the location with emissions, largest first */
    record LocationEmissions(Location location, List<Region> regions) {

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

        /** Comma-separated. */
        String codes() {
            return regions.stream()
                    .sorted(Comparator.comparing(Region::provider).thenComparing(Region::code))
                    .map(Region::code)
                    .collect(Collectors.joining(", "));
        }
    }

    static EmissionsByLocation of(EmissionsByRegion emissions, RegionCatalog catalog) {
        Map<Location, List<Region>> regionsByLocation = new LinkedHashMap<>();
        Map<CloudProvider, Double> global = new EnumMap<>(CloudProvider.class);
        Map<CloudProvider, Double> unknown = new EnumMap<>(CloudProvider.class);
        unknown.putAll(emissions.unknownCo2Kg());
        for (Region region : emissions.regions()) {
            Optional<Location> location = catalog.locationOf(region.provider(), region.code());
            if (region.isGlobal()) {
                global.merge(region.provider(), region.co2Kg(), Double::sum);
            } else if (location.isEmpty()) {
                unknown.merge(region.provider(), region.co2Kg(), Double::sum);
            } else {
                regionsByLocation.computeIfAbsent(location.get(), l -> new ArrayList<>()).add(region);
            }
        }
        List<LocationEmissions> locations = regionsByLocation.entrySet().stream()
                .map(entry -> new LocationEmissions(entry.getKey(), entry.getValue()))
                .sorted(LocationEmissions.LARGEST_FIRST)
                .toList();
        return new EmissionsByLocation(locations, global, unknown);
    }
}
