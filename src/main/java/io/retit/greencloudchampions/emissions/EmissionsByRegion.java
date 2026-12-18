package io.retit.greencloudchampions.emissions;

import io.retit.greencloudchampions.team.CloudProvider;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Emissions in one period by region.
 *
 * @param regions      largest first
 * @param unknownCo2Kg by provider, the part of its emissions without a known region, only if
 *                     above 0
 */
public record EmissionsByRegion(List<Region> regions, Map<CloudProvider, Double> unknownCo2Kg) {

    /** @param code as the provider delivers it, e.g. eu-central-1 */
    public record Region(CloudProvider provider, String code, double co2Kg) {

        /** AWS's code for the emissions that aren't specific to a region. */
        private static final String GLOBAL = "global";

        public static Region of(CarbonRegionEntry entry) {
            return new Region(entry.provider, entry.region, entry.co2Kg);
        }

        public boolean isGlobal() {
            return isGlobal(provider, code);
        }

        public static boolean isGlobal(CloudProvider provider, String code) {
            return provider == CloudProvider.AWS && GLOBAL.equals(code);
        }
    }

    private static final Comparator<Region> LARGEST_FIRST = Comparator.comparingDouble(Region::co2Kg).reversed()
            .thenComparing(Region::provider)
            .thenComparing(Region::code);

    public static final EmissionsByRegion NONE = new EmissionsByRegion(List.of(), Map.of());

    public EmissionsByRegion {
        regions = regions.stream().sorted(LARGEST_FIRST).toList();
        Map<CloudProvider, Double> byProvider = new EnumMap<>(CloudProvider.class);
        byProvider.putAll(unknownCo2Kg);
        unknownCo2Kg = Collections.unmodifiableMap(byProvider);
    }

    /**
     * {@code regions} without those without emissions, and the rest of each provider's
     * total in {@code emissions} as unknown. The rest is rounded like the stored values,
     * so that it is 0 rather than a rounding error when every region is known.
     *
     * @param regions those of the providers in {@code emissions}, as stored
     */
    public static EmissionsByRegion of(Emissions emissions, List<Region> regions) {
        Map<CloudProvider, Double> unknownCo2Kg = new EnumMap<>(CloudProvider.class);
        for (CloudProvider provider : CloudProvider.values()) {
            Double total = emissions.co2KgOf(provider);
            if (total == null) {
                continue;
            }
            double known = regions.stream()
                    .filter(region -> region.provider() == provider)
                    .mapToDouble(Region::co2Kg)
                    .sum();
            double unknown = Emissions.roundAsStored(total - known);
            if (unknown > 0) {
                unknownCo2Kg.put(provider, unknown);
            }
        }
        return new EmissionsByRegion(regions.stream().filter(region -> region.co2Kg() > 0).toList(), unknownCo2Kg);
    }

    public static EmissionsByRegion sum(Collection<EmissionsByRegion> all) {
        Map<CloudProvider, Map<String, Double>> co2KgByRegion = new EnumMap<>(CloudProvider.class);
        Map<CloudProvider, Double> unknownCo2Kg = new EnumMap<>(CloudProvider.class);
        for (EmissionsByRegion emissions : all) {
            emissions.regions().forEach(region -> co2KgByRegion
                    .computeIfAbsent(region.provider(), provider -> new HashMap<>())
                    .merge(region.code(), region.co2Kg(), Double::sum));
            emissions.unknownCo2Kg().forEach((provider, co2Kg) -> unknownCo2Kg.merge(provider, co2Kg, Double::sum));
        }
        List<Region> regions = new ArrayList<>();
        co2KgByRegion.forEach((provider, byCode) ->
                byCode.forEach((code, co2Kg) -> regions.add(new Region(provider, code, co2Kg))));
        return new EmissionsByRegion(regions, unknownCo2Kg);
    }
}
