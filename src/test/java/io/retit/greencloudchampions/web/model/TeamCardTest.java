package io.retit.greencloudchampions.web.model;

import io.retit.greencloudchampions.achievement.AchievementType;
import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion;
import io.retit.greencloudchampions.leaderboard.HistoryPoint;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator;
import io.retit.greencloudchampions.leaderboard.LeaderboardCalculator.TeamEmissions;
import io.retit.greencloudchampions.leaderboard.RankedTeam;
import io.retit.greencloudchampions.team.TeamInfo;
import io.retit.greencloudchampions.web.format.Trend;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TeamCardTest {

    @Test
    void showsTheTeamAndItsEmissions() {
        TeamCard card = TeamCard.of(new RankedTeam(5, new TeamInfo(1L, "Alpha", "#4CAF50", "🌱"),
                Emissions.ofProviders(1.0, 20.0, 3000.0), 4000.0, 24.5, 980.0, 12.345, EmissionsByRegion.NONE,
                List.of(), List.of(new HistoryPoint("2026-03", Emissions.ofProviders(1.0, null, 2.5)))),
                ranks(2, 3, 5));

        assertEquals(2, card.rank());
        assertEquals("rank-2", card.rankClass());
        assertEquals(List.of(new TeamCard.Rank("reduction", 2), new TeamCard.Rank("saved", 3),
                new TeamCard.Rank("total", 5)), card.ranks());
        assertEquals("Alpha", card.name());
        assertEquals("3.02 t", card.total());
        assertEquals(new TeamCard.Reduction(Trend.POSITIVE, "↓ 24.5% · 980 kg"), card.reduction());
        assertEquals(new TeamCard.Share("12.3%", "12.35%", 12.345), card.share());
        assertEquals(new TeamCard.Providers("1.0 kg", "20 kg", "3.00 t"), card.providers());
        assertEquals(new Chart("""
                [{"period":"2026-03","totalCo2Kg":3.5,"awsCo2Kg":1.0,"gcpCo2Kg":2.5}]""", "March 2026"), card.chart());
    }

    @Test
    void withoutData_showsThatItIsMissing() {
        TeamCard card = TeamCard.of(new RankedTeam(4, new TeamInfo(1L, "Alpha", "#4CAF50", null),
                Emissions.NONE, null, null, null, null, EmissionsByRegion.NONE,
                List.of(), List.of(new HistoryPoint("2026-02", Emissions.NONE), new HistoryPoint("2026-03", Emissions.NONE))),
                ranks(4, 4, 4));

        assertEquals("", card.rankClass());
        assertEquals("🌍", card.icon());
        assertEquals("—", card.total());
        assertEquals(new TeamCard.Reduction(Trend.NEUTRAL, "—"), card.reduction());
        assertEquals(new TeamCard.Share("—", "—", 0), card.share());
        assertEquals(new TeamCard.Providers("—", "—", "—"), card.providers());
        assertNull(card.chart());
    }

    @Test
    void reduction_ofAnIncrease_showsTheKgWithTheArrowOnly() {
        assertEquals(new TeamCard.Reduction(Trend.NEGATIVE, "↑ 12.5% · 1.25 t"), TeamCard.Reduction.of(-12.5, -1250.0));
    }

    @Test
    void reduction_ofAnIncreaseThatRoundsToZero_keepsTheArrow() {
        assertEquals(new TeamCard.Reduction(Trend.NEGATIVE, "↑ < 0.1% · 26 kg"), TeamCard.Reduction.of(-0.027, -25.8));
    }

    @Test
    void reduction_withoutAChange_leavesOutTheKg() {
        assertEquals(new TeamCard.Reduction(Trend.NEUTRAL, "0.0%"), TeamCard.Reduction.of(1e-13, 1e-12));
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
    void listOf_ranksTeamsWithATinyShareLikeTheOthers() {
        String period = "2026-08";
        String previous = "2026-07";
        List<TeamCard> cards = TeamCard.listOf(new LeaderboardCalculator(period, List.of(), List.of(
                emissions(1, "Platform", Map.of(previous, 1000.0, period, 1500.0)),
                emissions(2, "Data", Map.of(previous, 2000.0, period, 1900.0)),
                emissions(3, "Sandbox", Map.of(previous, 20.0, period, 4.0))))
                .leaderboard(Map.of()).teams());

        assertEquals(List.of("Sandbox", "Data", "Platform"), cards.stream().map(TeamCard::name).toList(),
                "The min share should only apply to the Reduction Champion");
        assertEquals(List.of(1, 2, 3), cards.stream().map(TeamCard::rank).toList());
    }

    @Test
    void listOf_hasTheRanksOfEveryOrder() {
        List<TeamCard> cards = TeamCard.listOf(List.of(
                ranked(1, "Small", 50.0, 5.0),
                ranked(2, "Growing", -5.0, -20.0),
                ranked(3, "Large", 10.0, 100.0)));

        assertEquals(List.of("Small", "Large", "Growing"), cards.stream().map(TeamCard::name).toList());
        assertEquals(List.of(new TeamCard.Rank("reduction", 1), new TeamCard.Rank("saved", 2),
                new TeamCard.Rank("total", 1)), cards.get(0).ranks());
        assertEquals(List.of(new TeamCard.Rank("reduction", 2), new TeamCard.Rank("saved", 1),
                new TeamCard.Rank("total", 3)), cards.get(1).ranks(), "The large team should save the most kg");
        assertEquals(List.of(new TeamCard.Rank("reduction", 3), new TeamCard.Rank("saved", 3),
                new TeamCard.Rank("total", 2)), cards.get(2).ranks());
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
        return ranked(rank, name, reductionPercent, null);
    }

    private static RankedTeam ranked(int rank, String name, Double reductionPercent, Double savedCo2Kg) {
        return new RankedTeam(rank, new TeamInfo((long) rank, name, "#4CAF50", null), Emissions.NONE,
                null, reductionPercent, savedCo2Kg, null, EmissionsByRegion.NONE, List.of(), List.of());
    }

    private static TeamEmissions emissions(long id, String name, Map<String, Double> co2KgByPeriod) {
        return new TeamEmissions(new TeamInfo(id, name, "#4CAF50", null),
                co2KgByPeriod.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                        co2Kg -> Emissions.ofProviders(co2Kg.getValue(), null, null))),
                List.of());
    }

    private static Map<SortOrder, Integer> ranks(int reduction, int saved, int total) {
        Map<SortOrder, Integer> ranks = new EnumMap<>(SortOrder.class);
        ranks.put(SortOrder.REDUCTION, reduction);
        ranks.put(SortOrder.SAVED, saved);
        ranks.put(SortOrder.TOTAL, total);
        return ranks;
    }
}
