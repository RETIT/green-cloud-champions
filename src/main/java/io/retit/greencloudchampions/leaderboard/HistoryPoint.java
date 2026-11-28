package io.retit.greencloudchampions.leaderboard;

import io.retit.greencloudchampions.emissions.Emissions;

/**
 * A month of a history.
 *
 * @param emissions {@link Emissions#NONE} without data
 */
public record HistoryPoint(String period, Emissions emissions) {
}
