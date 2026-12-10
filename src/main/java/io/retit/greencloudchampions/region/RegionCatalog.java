package io.retit.greencloudchampions.region;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.retit.greencloudchampions.team.CloudProvider;
import jakarta.inject.Singleton;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The known regions of the providers and where they are, from src/main/resources/map,
 * together with the map they are drawn on.
 */
@Singleton
public class RegionCatalog {

    private static final String BASE_MAP = "map/base.json";
    private static final String REGIONS = "map/regions.json";

    /** A location as regions.json lists it, with the regions by lowercase provider name. */
    record Entry(String id, String name, double lat, double lon, Map<String, List<String>> regions) {}

    private final BaseMap baseMap;
    private final List<Location> locations;
    private final Map<CloudProvider, Map<String, Location>> locationsByRegion = new EnumMap<>(CloudProvider.class);

    public RegionCatalog() {
        ObjectMapper mapper = new ObjectMapper();
        baseMap = read(mapper, BASE_MAP, BaseMap.class);
        locations = Stream.of(read(mapper, REGIONS, Entry[].class)).map(this::toLocation).toList();
        Set<String> ids = new HashSet<>();
        for (Location location : locations) {
            if (!ids.add(location.id())) {
                throw new IllegalStateException("Location " + location.id() + " is listed twice in " + REGIONS);
            }
            location.regions().forEach((provider, codes) -> codes.forEach(code -> index(provider, code, location)));
        }
    }

    public BaseMap baseMap() {
        return baseMap;
    }

    /** In the order of regions.json. */
    public List<Location> locations() {
        return locations;
    }

    /** Empty for codes missing from the catalog, such as AWS's global emissions. */
    public Optional<Location> locationOf(CloudProvider provider, String region) {
        return Optional.ofNullable(locationsByRegion.getOrDefault(provider, Map.of()).get(region));
    }

    private Location toLocation(Entry entry) {
        Map<CloudProvider, List<String>> regions = new EnumMap<>(CloudProvider.class);
        entry.regions().forEach((provider, codes) ->
                regions.put(CloudProvider.valueOf(provider.toUpperCase(Locale.ROOT)), List.copyOf(codes)));
        return new Location(entry.id(), entry.name(), Collections.unmodifiableMap(regions),
                baseMap.project(entry.lat(), entry.lon()));
    }

    private void index(CloudProvider provider, String code, Location location) {
        Location other = locationsByRegion.computeIfAbsent(provider, p -> new HashMap<>()).putIfAbsent(code, location);
        if (other != null) {
            throw new IllegalStateException(provider + " region " + code + " is listed at both "
                    + other.id() + " and " + location.id() + " in " + REGIONS);
        }
    }

    private static <T> T read(ObjectMapper mapper, String resource, Class<T> type) {
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException(resource + " is missing");
            }
            return mapper.readValue(in, type);
        } catch (IOException e) {
            throw new UncheckedIOException("Invalid " + resource, e);
        }
    }
}
