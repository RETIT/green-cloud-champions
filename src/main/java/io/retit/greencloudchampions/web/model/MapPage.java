package io.retit.greencloudchampions.web.model;

import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.region.RegionCatalog;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The world map and the team list next to it, built from the same emissions by location.
 *
 * @param teams all teams, then each team
 */
public record MapPage(MapView map, List<TeamListEntry> teams) {

    public static MapPage of(Dashboard dashboard, RegionCatalog catalog) {
        EmissionsByLocation allTeams = EmissionsByLocation.of(dashboard.summary().regions(), catalog);
        Map<Long, EmissionsByLocation> byTeam = dashboard.leaderboard().teams().stream()
                .collect(Collectors.toMap(team -> team.team().id(),
                        team -> EmissionsByLocation.of(team.regions(), catalog)));
        return new MapPage(MapView.of(dashboard, allTeams, byTeam, catalog.baseMap()),
                TeamListEntry.listOf(dashboard, allTeams, byTeam));
    }
}
