package io.retit.greencloudchampions.achievement;

import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.emissions.Reductions;

import java.time.Month;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The rules of all achievements except the custom ones, the same for the stored data and the
 * demo data. Emissions are compared by their daily averages, see {@link Reductions}.
 */
public final class AchievementRules {

    /** Far above the rounding errors of calculated percentages, and far below any real change. */
    private static final double ROUNDING_ERROR_PERCENT = 1e-9;

    /**
     * Reduction Champion: teams below this share of the company's emissions in the
     * previous month do not compete, as small footprints swing by large percentages.
     */
    private static final double HIGHEST_REDUCTION_MIN_SHARE_PERCENT = 1.0;

    /** Big Saver: the number of previous months the baseline averages over. */
    private static final int BIG_SAVER_BASELINE_MONTHS = 3;

    /** Big Saver: the minimum reduction vs. the baseline in percent. */
    private static final double BIG_SAVER_MIN_PERCENT = 20.0;

    /** Green Streak: the minimum reduction vs. the month before for a month to count, in percent. */
    private static final double GREEN_STREAK_MIN_PERCENT = 2.0;

    /** Green Streak: the thresholds, as streak lengths in months, ascending. */
    private static final List<Integer> GREEN_STREAK_THRESHOLDS = List.of(3, 6, 12);

    /** Personal Best: the minimum number of earlier months with data. */
    private static final int PERSONAL_BEST_MIN_EARLIER_MONTHS = 6;

    /** Personal Best: the minimum reduction vs. the previous best in percent. */
    private static final double PERSONAL_BEST_MIN_PERCENT = 5.0;

    /** Annual Improver: the thresholds, as minimum reductions in percent, ascending. */
    private static final List<Integer> ANNUAL_IMPROVER_THRESHOLDS = List.of(10, 25, 50);

    private AchievementRules() {
    }

    /**
     * What a team earned for {@code period}.
     *
     * @param threshold     null for types without thresholds
     * @param measuredValue see {@link AchievementType}, or null
     */
    public record Award(Long teamId, AchievementType type, String period, Integer threshold, Double measuredValue) {}

    /**
     * The awards of all teams with data for {@code period}, using only the data up to it.
     *
     * @param emissionsByTeam by team ID, then by period, may include later periods
     * @param earlierAwards   those up to {@code period}, at least the Green Streaks, as each of
     *                        their thresholds is awarded once per streak
     */
    public static List<Award> evaluate(String period, Map<Long, Map<String, Emissions>> emissionsByTeam,
                                       Collection<Award> earlierAwards) {
        List<TeamHistory> histories = emissionsByTeam.entrySet().stream()
                .filter(team -> team.getValue().containsKey(period))
                .map(team -> new TeamHistory(team.getKey(), team.getValue()))
                .toList();

        List<Award> awards = new ArrayList<>();
        highestReduction(histories, period).ifPresent(awards::add);
        mostCo2Saved(histories, period).ifPresent(awards::add);
        for (TeamHistory history : histories) {
            bigSaver(history, period).ifPresent(awards::add);
            greenStreak(history, period, earlierAwards).ifPresent(awards::add);
            personalBest(history, period).ifPresent(awards::add);
            annualImprover(history, period).ifPresent(awards::add);
        }
        return awards;
    }

    private record TeamHistory(Long teamId, Map<String, Emissions> byPeriod) {

        /** Null without data. */
        Double total(String period) {
            return byPeriod.getOrDefault(period, Emissions.NONE).totalCo2Kg();
        }

        /** Null without data. */
        Double perDay(String period) {
            return Reductions.perDay(total(period), period);
        }

        /** The daily average over all of {@code periods}, or null if any lacks data. */
        Double perDayOver(List<String> periods) {
            double co2Kg = 0;
            int days = 0;
            for (String period : periods) {
                Double total = total(period);
                if (total == null) {
                    return null;
                }
                co2Kg += total;
                days += Periods.lengthInDays(period);
            }
            return co2Kg / days;
        }

        /** Vs. the month before, in percent, or null. */
        Double reduction(String period) {
            return Reductions.percent(perDay(Periods.previous(period)), perDay(period));
        }

        /** Vs. the month before, in kg, or null. */
        Double saved(String period) {
            return Reductions.savedKg(period, perDay(Periods.previous(period)), perDay(period));
        }

        Award award(AchievementType type, String period, Integer threshold, Double measuredValue) {
            return new Award(teamId, type, period, threshold, measuredValue);
        }
    }

    /**
     * Reduction Champion: the largest reduction vs. the previous month in percent, among
     * the teams with at least {@value #HIGHEST_REDUCTION_MIN_SHARE_PERCENT} % of the
     * company's emissions in the previous month.
     */
    private static Optional<Award> highestReduction(List<TeamHistory> histories, String period) {
        String previous = Periods.previous(period);
        Predicate<Double> competes = highestReductionCompetitors(histories.stream()
                .map(history -> history.total(previous))
                .toList());
        return histories.stream()
                .filter(history -> competes.test(history.total(previous)))
                .filter(history -> history.reduction(period) != null && history.reduction(period) > 0)
                .max(byValue(history -> history.reduction(period), period))
                .map(best -> best.award(AchievementType.HIGHEST_REDUCTION, period, null, best.reduction(period)));
    }

    /**
     * Tells by a team's total in the previous month whether it competes for the Reduction
     * Champion, given the previous month's totals of all teams with data for the month.
     */
    static Predicate<Double> highestReductionCompetitors(Collection<Double> companyPreviousCo2Kg) {
        double companyCo2Kg = companyPreviousCo2Kg.stream()
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .sum();
        return co2Kg -> co2Kg != null
                && reaches(co2Kg / companyCo2Kg * 100.0, HIGHEST_REDUCTION_MIN_SHARE_PERCENT);
    }

    /**
     * Most CO₂e Saved: the largest saving in kg vs. the previous month's daily rate over
     * the days of {@code period}, see {@link Reductions#savedKg}. Favors large teams, as
     * Reduction Champion favors small ones.
     */
    private static Optional<Award> mostCo2Saved(List<TeamHistory> histories, String period) {
        return histories.stream()
                .filter(history -> history.saved(period) != null && history.saved(period) > 0)
                .max(byValue(history -> history.saved(period), period))
                .map(best -> best.award(AchievementType.MOST_CO2_SAVED, period, null, best.saved(period)));
    }

    /** The largest {@code value} is the best, ties go to the lowest total, like on the leaderboard. */
    private static Comparator<TeamHistory> byValue(Function<TeamHistory, Double> value, String period) {
        return Comparator.comparing(value, Reductions.ORDER)
                .thenComparing(history -> history.total(period), Comparator.reverseOrder());
    }

    /**
     * Big Saver: every team at least {@value #BIG_SAVER_MIN_PERCENT} % below its average
     * over the previous {@value #BIG_SAVER_BASELINE_MONTHS} months, which all need data.
     * The longer baseline does not reward returning to normal after a spike.
     */
    private static Optional<Award> bigSaver(TeamHistory history, String period) {
        List<String> baseline = Periods.window(Periods.previous(period), BIG_SAVER_BASELINE_MONTHS);
        Double reduction = Reductions.percent(history.perDayOver(baseline), history.perDay(period));
        return reaches(reduction, BIG_SAVER_MIN_PERCENT)
                ? Optional.of(history.award(AchievementType.BIG_SAVER, period, null, reduction))
                : Optional.empty();
    }

    /**
     * Green Streak: every team at least {@value #GREEN_STREAK_MIN_PERCENT} % below the
     * month before for {@link #GREEN_STREAK_THRESHOLDS} months in a row, at the highest
     * threshold reached. Each threshold is granted once per streak, which a gap in the
     * history or a month without enough reduction ends.
     */
    private static Optional<Award> greenStreak(TeamHistory history, String period, Collection<Award> earlierAwards) {
        int length = 0;
        YearMonth month = Periods.toYearMonth(period);
        while (reaches(history.reduction(month.toString()), GREEN_STREAK_MIN_PERCENT)) {
            length++;
            month = month.minusMonths(1);
        }
        String streakStart = month.plusMonths(1).toString();
        return highestThreshold(GREEN_STREAK_THRESHOLDS, length)
                .filter(threshold -> earlierAwards.stream()
                        .filter(award -> award.type() == AchievementType.GREEN_STREAK)
                        .filter(award -> award.teamId().equals(history.teamId()))
                        // YYYY-MM strings sort chronologically
                        .filter(award -> award.period().compareTo(streakStart) >= 0)
                        .noneMatch(award -> award.threshold() != null && award.threshold() >= threshold))
                .map(threshold -> history.award(AchievementType.GREEN_STREAK, period, threshold, null));
    }

    /**
     * Personal Best: every team at least {@value #PERSONAL_BEST_MIN_PERCENT} % below its
     * lowest earlier month, with data for at least
     * {@value #PERSONAL_BEST_MIN_EARLIER_MONTHS} earlier months, so that a short history
     * does not make every reduction a record.
     */
    private static Optional<Award> personalBest(TeamHistory history, String period) {
        List<Double> earlier = history.byPeriod().keySet().stream()
                .filter(p -> p.compareTo(period) < 0)
                .map(history::perDay)
                .filter(Objects::nonNull)
                .toList();
        if (earlier.size() < PERSONAL_BEST_MIN_EARLIER_MONTHS) {
            return Optional.empty();
        }
        Double reduction = Reductions.percent(Collections.min(earlier), history.perDay(period));
        return reaches(reduction, PERSONAL_BEST_MIN_PERCENT)
                ? Optional.of(history.award(AchievementType.PERSONAL_BEST, period, null, reduction))
                : Optional.empty();
    }

    /**
     * Annual Improver, only for December: every team whose calendar year is
     * {@link #ANNUAL_IMPROVER_THRESHOLDS} % below the previous one, at the highest
     * threshold reached. Requires data for every month of both years. Comparing whole
     * years leaves out seasonal changes, e.g. of the grid's carbon intensity.
     */
    private static Optional<Award> annualImprover(TeamHistory history, String period) {
        YearMonth month = Periods.toYearMonth(period);
        if (month.getMonth() != Month.DECEMBER) {
            return Optional.empty();
        }
        List<String> year = Periods.window(period, 12);
        List<String> previousYear = Periods.window(month.minusYears(1).toString(), 12);
        Double reduction = Reductions.percent(history.perDayOver(previousYear), history.perDayOver(year));
        if (reduction == null) {
            return Optional.empty();
        }
        return highestThreshold(ANNUAL_IMPROVER_THRESHOLDS, reduction)
                .map(threshold -> history.award(AchievementType.ANNUAL_IMPROVER, period, threshold, reduction));
    }

    /**
     * Whether {@code percent} is at least {@code minPercent}, also if it is exactly that but
     * calculated slightly too low due to floating-point rounding errors. False if null.
     */
    static boolean reaches(Double percent, double minPercent) {
        return percent != null && percent >= minPercent - ROUNDING_ERROR_PERCENT;
    }

    /** The highest of {@code thresholds} that {@code value} reaches, if any. */
    private static Optional<Integer> highestThreshold(List<Integer> thresholds, double value) {
        return thresholds.stream()
                .filter(threshold -> reaches(value, threshold))
                .max(Integer::compare);
    }

    /** What {@code award} was awarded for, quoting its value. */
    static String describe(Award award) {
        return switch (award.type()) {
            case HIGHEST_REDUCTION -> String.format(Locale.ROOT,
                    "Largest reduction of all teams: %.1f%% less CO₂e per day than in the previous month",
                    award.measuredValue());
            case MOST_CO2_SAVED -> String.format(Locale.ROOT,
                    "Most CO₂e saved of all teams: %.1f kg less than at the previous month's daily rate",
                    award.measuredValue());
            case BIG_SAVER -> String.format(Locale.ROOT,
                    "%.1f%% less CO₂e per day than on average over the previous %d months",
                    award.measuredValue(), BIG_SAVER_BASELINE_MONTHS);
            case GREEN_STREAK -> String.format(Locale.ROOT,
                    "%d months in a row with at least %.0f%% less CO₂e per day than in the month before",
                    award.threshold(), GREEN_STREAK_MIN_PERCENT);
            case PERSONAL_BEST -> String.format(Locale.ROOT,
                    "Lowest CO₂e per day since tracking began, %.1f%% below the previous best",
                    award.measuredValue());
            case ANNUAL_IMPROVER -> {
                int year = Periods.year(award.period());
                yield String.format(Locale.ROOT, "%.1f%% less CO₂e per day in %d than in %d",
                        award.measuredValue(), year, year - 1);
            }
            case CUSTOM -> throw new IllegalArgumentException("Custom achievements are described by an admin");
        };
    }

    /** What achievements of {@code type} are awarded for; null for {@link AchievementType#CUSTOM}. */
    public static String criteria(AchievementType type) {
        return switch (type) {
            case HIGHEST_REDUCTION -> String.format(Locale.ROOT,
                    "The largest reduction of all teams in CO₂e per day vs. the previous month. "
                            + "Teams below %.0f%% of the company's emissions do not compete.",
                    HIGHEST_REDUCTION_MIN_SHARE_PERCENT);
            case MOST_CO2_SAVED ->
                    "The most CO₂e saved of all teams vs. the previous month's daily rate.";
            case BIG_SAVER -> String.format(Locale.ROOT,
                    "At least %.0f%% less CO₂e per day than on average over the previous %d months.",
                    BIG_SAVER_MIN_PERCENT, BIG_SAVER_BASELINE_MONTHS);
            case GREEN_STREAK -> String.format(Locale.ROOT,
                    "%s months in a row with at least %.0f%% less CO₂e per day than in the month before.",
                    joinThresholds(GREEN_STREAK_THRESHOLDS), GREEN_STREAK_MIN_PERCENT);
            case PERSONAL_BEST -> String.format(Locale.ROOT,
                    "The lowest CO₂e per day since tracking began, at least %.0f%% below the previous "
                            + "best, with data for at least %d earlier months.",
                    PERSONAL_BEST_MIN_PERCENT, PERSONAL_BEST_MIN_EARLIER_MONTHS);
            case ANNUAL_IMPROVER -> String.format(Locale.ROOT,
                    "At least %s%% less CO₂e per day over a calendar year than over the year before.",
                    joinThresholds(ANNUAL_IMPROVER_THRESHOLDS));
            case CUSTOM -> null;
        };
    }

    /**
     * How many of {@code type}'s current thresholds {@code threshold} reaches, e.g. 3 for
     * a 12-month green streak; null if none.
     */
    public static Integer tier(AchievementType type, Integer threshold) {
        if (threshold == null) {
            return null;
        }
        long reached = thresholds(type).stream().filter(t -> threshold >= t).count();
        return reached > 0 ? (int) reached : null;
    }

    private static List<Integer> thresholds(AchievementType type) {
        return switch (type) {
            case GREEN_STREAK -> GREEN_STREAK_THRESHOLDS;
            case ANNUAL_IMPROVER -> ANNUAL_IMPROVER_THRESHOLDS;
            default -> List.of();
        };
    }

    /** {@code thresholds} as text, e.g., "3, 6 or 12". */
    private static String joinThresholds(List<Integer> thresholds) {
        List<String> names = thresholds.stream().map(String::valueOf).toList();
        return names.size() == 1
                ? names.getFirst()
                : String.join(", ", names.subList(0, names.size() - 1)) + " or " + names.getLast();
    }
}
