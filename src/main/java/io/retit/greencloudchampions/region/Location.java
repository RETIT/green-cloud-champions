package io.retit.greencloudchampions.region;

import io.retit.greencloudchampions.region.BaseMap.Point;
import io.retit.greencloudchampions.team.CloudProvider;

import java.util.List;
import java.util.Map;

/**
 * Where the regions of one or more providers are, shown as one dot on the map.
 *
 * @param id       e.g. frankfurt
 * @param regions  the codes of each provider's regions there, as the providers deliver them
 * @param position on the {@link BaseMap}
 */
public record Location(String id, String name, Map<CloudProvider, List<String>> regions, Point position) {
}
