package io.retit.greencloudchampions.web.model;

import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator.TeamEmissions;
import io.retit.greencloudchampions.region.RegionCatalog;
import io.retit.greencloudchampions.team.TeamInfo;
import io.retit.greencloudchampions.web.format.Trend;
import io.retit.greencloudchampions.web.model.TeamListEntry.LocationGroup;
import io.retit.greencloudchampions.web.model.TeamListEntry.ProviderTotal;
import io.retit.greencloudchampions.web.model.TeamListEntry.RegionRow;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static io.retit.greencloudchampions.team.CloudProvider.AWS;
import static io.retit.greencloudchampions.team.CloudProvider.AZURE;
import static io.retit.greencloudchampions.team.CloudProvider.GCP;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TeamListEntryTest {

    private static final RegionCatalog CATALOG = new RegionCatalog();

    private static final String PERIOD = "2026-08";
    private static final String PREVIOUS = "2026-07";

    private static final TeamInfo ALPHA = new TeamInfo(11L, "Alpha", "#4CAF50", "🌱");
    private static final TeamInfo BETA = new TeamInfo(12L, "Beta", "#3b8ecf", null);
    private static final TeamInfo GAMMA = new TeamInfo(13L, "Gamma", "#e09c1a", "⚡");

    @Test
    void team_showsItsEmissionsByLocation() {
        TeamListEntry alpha = listOf(
                new TeamEmissions(ALPHA,
                        Map.of(PREVIOUS, Emissions.ofProviders(200.0, null, null),
                                PERIOD, Emissions.ofProviders(100.0, 30.0, null)),
                        List.of(new Region(AWS, "us-east-1", 10.0),
                                new Region(AWS, "global", 25.0),
                                new Region(AWS, "eu-central-1", 60.0))))
                .get(1);

        assertEquals(1, alpha.rank());
        assertEquals("rank-1", alpha.rankClass());
        assertEquals("🌱", alpha.icon());
        assertEquals("130 kg", alpha.total());
        assertEquals(new TeamCard.Reduction(Trend.POSITIVE, "↓ 35.0%"), alpha.reduction());
        assertEquals(List.of(new ProviderTotal("AWS", "100 kg"), new ProviderTotal("Azure", "30 kg")),
                alpha.providers());
        assertEquals(List.of(
                new LocationGroup("frankfurt", "Frankfurt", "60 kg",
                        List.of(new RegionRow("AWS", "eu-central-1", null))),
                new LocationGroup("virginia", "Virginia", "10 kg",
                        List.of(new RegionRow("AWS", "us-east-1", null))),
                new LocationGroup(null, "Global (not region-specific)", "25 kg",
                        List.of(new RegionRow("AWS", null, null))),
                new LocationGroup(null, "Region unknown", "35 kg",
                        List.of(new RegionRow("Azure", null, "30 kg"), new RegionRow("AWS", null, "5.0 kg")))),
                alpha.breakdown());
        assertTrue(alpha.hasData());
        assertEquals("11", alpha.selection(), "The team's ID, not its rank");
    }

    @Test
    void allTeams_comeFirstAndAddUpTheTeams() {
        List<TeamListEntry> entries = listOf(
                new TeamEmissions(ALPHA,
                        Map.of(PERIOD, Emissions.ofProviders(100.0, null, 20.0)),
                        List.of(new Region(AWS, "eu-central-1", 60.0), new Region(AWS, "global", 40.0))),
                new TeamEmissions(BETA,
                        Map.of(PERIOD, Emissions.ofProviders(50.0, 10.0, null)),
                        List.of(new Region(AWS, "eu-central-1", 30.0), new Region(AZURE, "westeurope", 10.0))),
                new TeamEmissions(GAMMA, Map.of(), List.of()));

        assertEquals(List.of("All teams", "Beta", "Alpha", "Gamma"),
                entries.stream().map(TeamListEntry::name).toList());

        TeamListEntry all = entries.getFirst();
        assertNull(all.rank());
        assertEquals("", all.rankClass());
        assertEquals("🏢", all.icon());
        assertEquals("180 kg", all.total());
        assertEquals(List.of(new ProviderTotal("AWS", "150 kg"), new ProviderTotal("Azure", "10 kg"),
                new ProviderTotal("GCP", "20 kg")), all.providers());
        assertEquals(List.of(
                new LocationGroup("frankfurt", "Frankfurt", "90 kg",
                        List.of(new RegionRow("AWS", "eu-central-1", null))),
                new LocationGroup("netherlands", "Netherlands", "10 kg",
                        List.of(new RegionRow("Azure", "westeurope", null))),
                new LocationGroup(null, "Global (not region-specific)", "40 kg",
                        List.of(new RegionRow("AWS", null, null))),
                new LocationGroup(null, "Region unknown", "40 kg",
                        List.of(new RegionRow("AWS", null, "20 kg"), new RegionRow("GCP", null, "20 kg")))),
                all.breakdown());
        assertTrue(all.hasData());
        assertEquals("all", all.selection());
    }

    @Test
    void regionsOfALocation_areGroupedAndSortedByTheirSum() {
        TeamListEntry alpha = listOf(new TeamEmissions(ALPHA, Map.of(PERIOD, Emissions.ofProviders(90.0, 60.0, 30.0)),
                List.of(new Region(AWS, "us-east-1", 70.0), new Region(AWS, "eu-central-1", 20.0),
                        new Region(AZURE, "germanywestcentral", 60.0), new Region(GCP, "europe-west3", 30.0))))
                .get(1);

        assertEquals(List.of(
                new LocationGroup("frankfurt", "Frankfurt", "110 kg", List.of(
                        new RegionRow("Azure", "germanywestcentral", "60 kg"),
                        new RegionRow("GCP", "europe-west3", "30 kg"),
                        new RegionRow("AWS", "eu-central-1", "20 kg"))),
                new LocationGroup("virginia", "Virginia", "70 kg",
                        List.of(new RegionRow("AWS", "us-east-1", null)))), alpha.breakdown());
    }

    @Test
    void regionsMissingFromTheCatalog_countAsUnknown() {
        TeamListEntry alpha = listOf(new TeamEmissions(ALPHA, Map.of(PERIOD, Emissions.ofProviders(100.0, 50.0, null)),
                List.of(new Region(AWS, "eu-central-1", 60.0), new Region(AWS, "xx-nowhere-1", 30.0),
                        new Region(AZURE, "nowhere", 50.0))))
                .get(1);

        assertEquals(List.of(
                new LocationGroup("frankfurt", "Frankfurt", "60 kg",
                        List.of(new RegionRow("AWS", "eu-central-1", null))),
                new LocationGroup(null, "Region unknown", "90 kg",
                        List.of(new RegionRow("Azure", null, "50 kg"), new RegionRow("AWS", null, "40 kg")))),
                alpha.breakdown());
    }

    @Test
    void teamWithoutData_hasNoProvidersOrRegions() {
        TeamListEntry beta = listOf(new TeamEmissions(BETA, Map.of(PREVIOUS, Emissions.ofProviders(10.0, null, null)),
                List.of())).get(1);

        assertEquals("🌍", beta.icon());
        assertEquals("—", beta.total());
        assertEquals(new TeamCard.Reduction(Trend.NEUTRAL, "—"), beta.reduction());
        assertEquals(List.of(), beta.providers());
        assertEquals(List.of(), beta.breakdown());
        assertFalse(beta.hasData());
    }

    @Test
    void allTeamsWithoutData_haveNoTotal() {
        TeamListEntry all = listOf(new TeamEmissions(ALPHA, Map.of(PREVIOUS, Emissions.ofProviders(10.0, null, null)),
                List.of())).getFirst();

        assertEquals("—", all.total());
        assertEquals(List.of(), all.providers());
        assertEquals(List.of(), all.breakdown());
        assertFalse(all.hasData());
    }

    @Test
    void teamWithoutEmissions_hasNoRegions() {
        TeamListEntry alpha = listOf(new TeamEmissions(ALPHA, Map.of(PERIOD, Emissions.ofProviders(0.0, null, null)),
                List.of(new Region(AWS, "eu-central-1", 0.0)))).get(1);

        assertEquals(List.of(new ProviderTotal("AWS", "0.0 kg")), alpha.providers());
        assertEquals(List.of(), alpha.breakdown());
        assertTrue(alpha.hasData());
    }

    private static List<TeamListEntry> listOf(TeamEmissions... teams) {
        LeaderboardCalculator calculator = new LeaderboardCalculator(PERIOD, List.of(PREVIOUS, PERIOD), List.of(teams));
        return TeamListEntry.listOf(new Dashboard(calculator.summary(), calculator.leaderboard(Map.of())), CATALOG);
    }
}
