package io.retit.greencloudchampions.leaderboard;

import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion;
import io.retit.greencloudchampions.team.TeamInfo;

import java.util.List;

/**
 * A team's place in the {@link Leaderboard}.
 *
 * @param emissions           {@link Emissions#NONE} without data, like the next four null
 * @param previousCo2Kg       the total of the previous period
 * @param reductionPercent    vs. the previous period, based on daily averages; positive = reduction
 * @param savedCo2Kg          vs. the previous period's daily average over the days of the period;
 *                            positive = saved
 * @param companySharePercent 0 to 100
 * @param achievements        latest first
 * @param history             up to and including the leaderboard's period, oldest first
 */
public record RankedTeam(
        int rank, TeamInfo team, Emissions emissions,
        Double previousCo2Kg, Double reductionPercent, Double savedCo2Kg,
        Double companySharePercent, EmissionsByRegion regions,
        List<AwardedAchievement> achievements, List<HistoryPoint> history
) {
}
