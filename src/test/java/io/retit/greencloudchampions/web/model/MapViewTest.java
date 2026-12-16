package io.retit.greencloudchampions.web.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator.TeamEmissions;
import io.retit.greencloudchampions.region.RegionCatalog;
import io.retit.greencloudchampions.team.TeamInfo;
import io.retit.greencloudchampions.web.model.MapView.Dot;
import io.retit.greencloudchampions.web.model.MapView.LegendSize;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.retit.greencloudchampions.team.CloudProvider.AWS;
import static io.retit.greencloudchampions.team.CloudProvider.AZURE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class MapViewTest {

    private static final RegionCatalog CATALOG = new RegionCatalog();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String PERIOD = "2026-08";
    private static final String PREVIOUS = "2026-07";

    private static final TeamInfo ALPHA = new TeamInfo(11L, "Alpha", "#4CAF50", "🌱");
    private static final TeamInfo BETA = new TeamInfo(12L, "Beta", "#3b8ecf", null);
    private static final TeamInfo GAMMA = new TeamInfo(13L, "Gamma", "#e09c1a", "⚡");

    /** 400 kg in all: Virginia 36%, Frankfurt 16%, Tokyo 1%, and the rest without a location. */
    private static final List<TeamEmissions> TEAMS = List.of(
            new TeamEmissions(ALPHA, Map.of(PERIOD, Emissions.ofProviders(50.0, 50.0, null)), List.of(
                    new Region(AWS, "eu-central-1", 34.0),
                    new Region(AZURE, "germanywestcentral", 30.0),
                    new Region(AWS, "global", 16.0))),
            new TeamEmissions(BETA, Map.of(PERIOD, Emissions.ofProviders(300.0, null, null)), List.of(
                    new Region(AWS, "us-east-1", 144.0),
                    new Region(AWS, "ap-northeast-1", 4.0),
                    new Region(AWS, "xx-nowhere-1", 100.0))),
            new TeamEmissions(GAMMA, Map.of(PREVIOUS, Emissions.ofProviders(10.0, null, null)), List.of()));

    @Test
    void dots_showAllTeamsLargestFirst() {
        MapView map = mapOf(TEAMS);

        assertEquals(List.of(
                new Dot("virginia", "Virginia", "us-east-1", 204.2, 104.2, 15.0),
                new Dot("frankfurt", "Frankfurt", "eu-central-1, germanywestcentral", 377.4, 79.8, 10.0),
                new Dot("tokyo", "Tokyo", "ap-northeast-1", 639.4, 108.6, MapView.MIN_RADIUS)), map.dots());
        assertEquals("All teams", map.caption());
        assertEquals(CATALOG.baseMap().viewBox(), map.viewBox());
        assertEquals(CATALOG.baseMap().land(), map.land());
        assertNull(map.note());
    }

    @Test
    void selections_haveTheValuesOfAllTeamsAndOfEachTeam() throws Exception {
        JsonNode selections = MAPPER.readTree(mapOf(TEAMS).selections());

        assertEquals(List.of("all", "11", "12", "13"), fieldNames(selections));
        JsonNode all = selections.get("all");
        assertEquals("All teams", all.get("caption").asText());
        assertEquals(List.of("virginia", "frankfurt", "tokyo"), fieldNames(all.get("dots")));
        assertEquals(15.0, all.get("dots").get("virginia").get("r").asDouble());

        JsonNode alpha = selections.get("11");
        assertEquals("Alpha", alpha.get("caption").asText());
        assertEquals(MAPPER.readTree("""
                {"frankfurt": {"r": 20.0, "regions": "eu-central-1, germanywestcentral",
                    "co2": "64 kg", "share": "64.0%", "providers": [
                    {"name": "AWS", "total": "34 kg"}, {"name": "Azure", "total": "30 kg"}]}}
                """), alpha.get("dots"));

        assertEquals("Beta", selections.get("12").get("caption").asText());
        assertEquals(List.of("virginia", "tokyo"), fieldNames(selections.get("12").get("dots")));
        assertEquals(MAPPER.readTree("{}"), selections.get("13").get("dots"), "Gamma has no data");
    }

    @Test
    void selections_haveOnlyTheRegionsOfTheirTeam() throws Exception {
        JsonNode selections = MAPPER.readTree(mapOf(List.of(
                new TeamEmissions(ALPHA, Map.of(PERIOD, Emissions.ofProviders(50.0, null, null)),
                        List.of(new Region(AWS, "eu-central-1", 50.0))),
                new TeamEmissions(BETA, Map.of(PERIOD, Emissions.ofProviders(null, 50.0, null)),
                        List.of(new Region(AZURE, "germanywestcentral", 50.0))))).selections());

        assertEquals("eu-central-1, germanywestcentral", frankfurtRegions(selections, "all"));
        assertEquals("eu-central-1", frankfurtRegions(selections, "11"));
        assertEquals("germanywestcentral", frankfurtRegions(selections, "12"));
    }

    @Test
    void notShown_isWhatHasNoLocation() throws Exception {
        MapView map = mapOf(TEAMS);
        JsonNode selections = MAPPER.readTree(map.selections());

        assertEquals("188 kg (47.0%) not shown: global or region unknown", map.notShown());
        assertEquals(map.notShown(), selections.get("all").get("notShown").asText());
        assertEquals("36 kg (36.0%) not shown: global or region unknown", selections.get("11").get("notShown").asText());
        assertEquals("152 kg (50.7%) not shown: region unknown", selections.get("12").get("notShown").asText());
        assertFalse(selections.get("13").has("notShown"), "Gamma has no data");
    }

    @Test
    void notShown_ofOnlyGlobalEmissions() {
        assertEquals("5.0 kg (10.0%) not shown: global", mapOf(List.of(new TeamEmissions(ALPHA,
                Map.of(PERIOD, Emissions.ofProviders(50.0, null, null)), List.of(
                        new Region(AWS, "eu-central-1", 45.0),
                        new Region(AWS, "global", 5.0))))).notShown());
    }

    @Test
    void notShown_isMissingWhenAllEmissionsHaveALocation() {
        assertNull(mapOf(List.of(new TeamEmissions(ALPHA,
                Map.of(PERIOD, Emissions.ofProviders(50.0, null, null)),
                List.of(new Region(AWS, "eu-central-1", 50.0))))).notShown());
    }

    @Test
    void radius_growsWithTheSquareRootOfTheShare() {
        assertEquals(MapView.MIN_RADIUS, MapView.radius(0));
        assertEquals(MapView.MIN_RADIUS, MapView.radius(0.01));
        assertEquals(12.5, MapView.radius(0.25));
        assertEquals(MapView.MAX_RADIUS, MapView.radius(1));
        assertEquals(MapView.MAX_RADIUS, MapView.radius(1.5));
    }

    @Test
    void legend_hasTheSizesOfTheDots() {
        List<LegendSize> legend = mapOf(TEAMS).legend();

        assertEquals(List.of("10%", "50%", "100%"), legend.stream().map(LegendSize::label).toList());
        assertEquals(2 * MapView.MAX_RADIUS / 720 * 100, legend.getLast().widthPercent(), 0.001);
    }

    @Test
    void periodWithoutRegions_hasANote() {
        MapView map = mapOf(List.of(new TeamEmissions(ALPHA,
                Map.of(PERIOD, Emissions.ofProviders(50.0, null, null)), List.of())));

        assertEquals(List.of(), map.dots());
        assertEquals("There is no regional data for August 2026, so all of its emissions count as “Region unknown”.",
                map.note());
    }

    @Test
    void periodWithoutEmissions_hasNoNote() {
        assertNull(mapOf(List.of(new TeamEmissions(ALPHA, Map.of(), List.of()))).note());
    }

    private static MapView mapOf(List<TeamEmissions> teams) {
        LeaderboardCalculator calculator = new LeaderboardCalculator(PERIOD, List.of(PREVIOUS, PERIOD), teams);
        return MapView.of(new Dashboard(calculator.summary(), calculator.leaderboard(Map.of())), CATALOG);
    }

    private static String frankfurtRegions(JsonNode selections, String selection) {
        return selections.get(selection).get("dots").get("frankfurt").get("regions").asText();
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
