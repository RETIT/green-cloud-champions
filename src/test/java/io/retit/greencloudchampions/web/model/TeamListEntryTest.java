package io.retit.greencloudchampions.web.model;

import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator.TeamEmissions;
import io.retit.greencloudchampions.region.RegionCatalog;
import io.retit.greencloudchampions.team.TeamInfo;
import io.retit.greencloudchampions.web.format.Trend;
import io.retit.greencloudchampions.web.model.TeamListEntry.ProviderTotal;
import io.retit.greencloudchampions.web.model.TeamListEntry.RegionRow;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static io.retit.greencloudchampions.team.CloudProvider.AWS;
import static io.retit.greencloudchampions.team.CloudProvider.AZURE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TeamListEntryTest {

    private static final RegionCatalog CATALOG = new RegionCatalog();

    private static final String PERIOD = "2026-08";
    private static final String PREVIOUS = "2026-07";

    private static final TeamInfo ALPHA = new TeamInfo(1L, "Alpha", "#4CAF50", "🌱");
    private static final TeamInfo BETA = new TeamInfo(2L, "Beta", "#3b8ecf", null);
    private static final TeamInfo GAMMA = new TeamInfo(3L, "Gamma", "#e09c1a", "⚡");

    @Test
    void team_showsItsEmissionsByRegion() {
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
                new RegionRow("eu-central-1", null, "AWS", "60 kg", "frankfurt"),
                new RegionRow("us-east-1", null, "AWS", "10 kg", "virginia"),
                new RegionRow(null, "Global (not region-specific)", "AWS", "25 kg", null),
                new RegionRow(null, "Region unknown", "AWS, Azure", "35 kg", null)), alpha.regions());
        assertTrue(alpha.hasData());
        assertFalse(alpha.open());
        assertEquals("1", alpha.selection());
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
        assertEquals(List.of(true, false, false, false),
                entries.stream().map(TeamListEntry::open).toList(), "Only all teams should be open");

        TeamListEntry all = entries.getFirst();
        assertNull(all.rank());
        assertEquals("", all.rankClass());
        assertEquals("🏢", all.icon());
        assertEquals("180 kg", all.total());
        assertEquals(List.of(new ProviderTotal("AWS", "150 kg"), new ProviderTotal("Azure", "10 kg"),
                new ProviderTotal("GCP", "20 kg")), all.providers());
        assertEquals(List.of(
                new RegionRow("eu-central-1", null, "AWS", "90 kg", "frankfurt"),
                new RegionRow("westeurope", null, "Azure", "10 kg", "netherlands"),
                new RegionRow(null, "Global (not region-specific)", "AWS", "40 kg", null),
                new RegionRow(null, "Region unknown", "AWS, GCP", "40 kg", null)), all.regions());
        assertTrue(all.hasData());
        assertEquals("all", all.selection());
    }

    @Test
    void regionsMissingFromTheCatalog_countAsUnknown() {
        TeamListEntry alpha = listOf(new TeamEmissions(ALPHA, Map.of(PERIOD, Emissions.ofProviders(100.0, 50.0, null)),
                List.of(new Region(AWS, "eu-central-1", 60.0), new Region(AWS, "xx-nowhere-1", 30.0),
                        new Region(AZURE, "nowhere", 50.0))))
                .get(1);

        assertEquals(List.of(
                new RegionRow("eu-central-1", null, "AWS", "60 kg", "frankfurt"),
                new RegionRow(null, "Region unknown", "AWS, Azure", "90 kg", null)), alpha.regions());
    }

    @Test
    void teamWithoutData_hasNoProvidersOrRegions() {
        TeamListEntry beta = listOf(new TeamEmissions(BETA, Map.of(PREVIOUS, Emissions.ofProviders(10.0, null, null)),
                List.of())).get(1);

        assertEquals("🌍", beta.icon());
        assertEquals("—", beta.total());
        assertEquals(new TeamCard.Reduction(Trend.NEUTRAL, "—"), beta.reduction());
        assertEquals(List.of(), beta.providers());
        assertEquals(List.of(), beta.regions());
        assertFalse(beta.hasData());
    }

    @Test
    void allTeamsWithoutData_haveNoTotal() {
        TeamListEntry all = listOf(new TeamEmissions(ALPHA, Map.of(PREVIOUS, Emissions.ofProviders(10.0, null, null)),
                List.of())).getFirst();

        assertEquals("—", all.total());
        assertEquals(List.of(), all.providers());
        assertEquals(List.of(), all.regions());
        assertFalse(all.hasData());
    }

    @Test
    void teamWithoutEmissions_hasNoRegions() {
        TeamListEntry alpha = listOf(new TeamEmissions(ALPHA, Map.of(PERIOD, Emissions.ofProviders(0.0, null, null)),
                List.of(new Region(AWS, "eu-central-1", 0.0)))).get(1);

        assertEquals(List.of(new ProviderTotal("AWS", "0.0 kg")), alpha.providers());
        assertEquals(List.of(), alpha.regions());
        assertTrue(alpha.hasData());
    }

    private static List<TeamListEntry> listOf(TeamEmissions... teams) {
        LeaderboardCalculator calculator = new LeaderboardCalculator(PERIOD, List.of(PREVIOUS, PERIOD), List.of(teams));
        return TeamListEntry.listOf(new Dashboard(calculator.summary(), calculator.leaderboard(Map.of())), CATALOG);
    }
}
