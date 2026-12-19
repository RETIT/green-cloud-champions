package io.retit.greencloudchampions.web.model;

import io.retit.greencloudchampions.achievement.AchievementType;
import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion;
import io.retit.greencloudchampions.leaderboard.HistoryPoint;
import io.retit.greencloudchampions.leaderboard.RankedTeam;
import io.retit.greencloudchampions.team.TeamInfo;
import io.retit.greencloudchampions.web.format.Trend;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TeamCardTest {

    @Test
    void showsTheTeamAndItsEmissions() {
        TeamCard card = TeamCard.of(new RankedTeam(5, new TeamInfo(1L, "Alpha", "#4CAF50", "🌱"),
                Emissions.ofProviders(1.0, 20.0, 3000.0), 4000.0, 24.5, 12.345, EmissionsByRegion.NONE,
                List.of(), List.of(new HistoryPoint("2026-03", Emissions.ofProviders(1.0, null, 2.5)))),
                ranks(2, 5));

        assertEquals(2, card.rank());
        assertEquals("rank-2", card.rankClass());
        assertEquals(List.of(new TeamCard.Rank("reduction", 2), new TeamCard.Rank("total", 5)), card.ranks());
        assertEquals("Alpha", card.name());
        assertEquals("3.02 t", card.total());
        assertEquals(new TeamCard.Reduction(Trend.POSITIVE, "↓ 24.5%"), card.reduction());
        assertEquals(new TeamCard.Share("12.3%", "12.35%", 12.345), card.share());
        assertEquals(new TeamCard.Providers("1.0 kg", "20 kg", "3.00 t"), card.providers());
        assertEquals(new Chart("""
                [{"period":"2026-03","totalCo2Kg":3.5,"awsCo2Kg":1.0,"gcpCo2Kg":2.5}]""", "March 2026"), card.chart());
    }

    @Test
    void withoutData_showsThatItIsMissing() {
        TeamCard card = TeamCard.of(new RankedTeam(4, new TeamInfo(1L, "Alpha", "#4CAF50", null),
                Emissions.NONE, null, null, null, EmissionsByRegion.NONE,
                List.of(), List.of(new HistoryPoint("2026-02", Emissions.NONE), new HistoryPoint("2026-03", Emissions.NONE))),
                ranks(4, 4));

        assertEquals("", card.rankClass());
        assertEquals("🌍", card.icon());
        assertEquals("—", card.total());
        assertEquals(new TeamCard.Reduction(Trend.NEUTRAL, "—"), card.reduction());
        assertEquals(new TeamCard.Share("—", "—", 0), card.share());
        assertEquals(new TeamCard.Providers("—", "—", "—"), card.providers());
        assertNull(card.chart());
    }

    @Test
    void listOf_sortsByTheBiggestReduction() {
        List<TeamCard> cards = TeamCard.listOf(List.of(
                ranked(1, "Alpha", 10.0),
                ranked(2, "Beta", null),
                ranked(3, "Gamma", 50.0),
                ranked(4, "Delta", -20.0),
                ranked(5, "Epsilon", 50.0)));

        assertEquals(List.of("Gamma", "Epsilon", "Alpha", "Delta", "Beta"), cards.stream().map(TeamCard::name).toList(),
                "Ties should be ranked by the lowest total, teams without a reduction last");
        assertEquals(List.of(1, 2, 3, 4, 5), cards.stream().map(TeamCard::rank).toList());
    }

    @Test
    void listOf_hasTheRanksOfEveryOrder() {
        List<TeamCard> cards = TeamCard.listOf(List.of(ranked(1, "Alpha", -5.0), ranked(2, "Beta", 5.0)));

        assertEquals(List.of(new TeamCard.Rank("reduction", 1), new TeamCard.Rank("total", 2)), cards.getFirst().ranks());
        assertEquals(List.of(new TeamCard.Rank("reduction", 2), new TeamCard.Rank("total", 1)), cards.getLast().ranks());
    }

    @Test
    void chart_ofSeveralMonths_leavesOutMissingValues() {
        Chart chart = Chart.of(List.of(
                new HistoryPoint("2026-02", Emissions.NONE),
                new HistoryPoint("2026-03", Emissions.ofProviders(null, 2.0, null))));

        assertEquals("Last 2 Months", chart.label());
        assertEquals("""
                [{"period":"2026-02"},{"period":"2026-03","totalCo2Kg":2.0,"azureCo2Kg":2.0}]""", chart.points());
    }

    @Test
    void collapsedCard_showsTheLatestThreeBadges() {
        TeamCard.Badges badges = TeamCard.Badges.of(Stream.of("A", "B", "C", "D", "E")
                .map(title -> new AwardedAchievement(1L, AchievementType.CUSTOM, title, null, null, "🧹",
                        "2026-03", null, null, null))
                .toList());

        assertEquals(5, badges.all().size());
        assertEquals(List.of("A", "B", "C"), badges.top().stream().map(Badge::label).toList());
        assertEquals(2, badges.more());
        assertEquals("D,\nE", badges.moreLabels());
    }

    private static RankedTeam ranked(int rank, String name, Double reductionPercent) {
        return new RankedTeam(rank, new TeamInfo((long) rank, name, "#4CAF50", null), Emissions.NONE,
                null, reductionPercent, null, EmissionsByRegion.NONE, List.of(), List.of());
    }

    private static Map<SortOrder, Integer> ranks(int reduction, int total) {
        Map<SortOrder, Integer> ranks = new EnumMap<>(SortOrder.class);
        ranks.put(SortOrder.REDUCTION, reduction);
        ranks.put(SortOrder.TOTAL, total);
        return ranks;
    }
}
