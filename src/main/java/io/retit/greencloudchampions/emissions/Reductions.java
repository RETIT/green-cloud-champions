package io.retit.greencloudchampions.emissions;

import java.util.Comparator;

/**
 * Reductions between periods, based on daily averages rather than totals, so that months
 * of different length are comparable: a 28-day February with the same daily emissions as
 * a 31-day January is no reduction.
 *
 * <p>Reductions are derived when reading rather than stored, so they follow every
 * revision of the previous period's data.
 */
public final class Reductions {

    /**
     * Totals are stored with 4 decimals and can be sums of several rounded amounts, so equal
     * daily emissions in months of different length can differ by a few ten-thousandths of a kg.
     */
    private static final double ROUNDING_ERROR_KG = 0.001;

    /**
     * Smallest first, for percentages and kg. Compares only 6 decimals, as equal reductions of
     * different totals can differ by floating-point rounding errors.
     */
    public static final Comparator<Double> ORDER =
            Comparator.comparingLong(reduction -> Math.round(reduction * 1_000_000));

    private Reductions() {
    }

    /**
     * {@link #percent} from {@code previousCo2Kg} in the period before {@code period} to
     * {@code co2Kg}, 0 if they only differ by rounding errors, also if both are 0.
     */
    public static Double fromPrevious(String period, Double previousCo2Kg, Double co2Kg) {
        Double savedKg = savedKgFromPrevious(period, previousCo2Kg, co2Kg);
        if (savedKg != null && savedKg == 0) {
            return 0.0;
        }
        return percent(perDay(previousCo2Kg, Periods.previous(period)), perDay(co2Kg, period));
    }

    /**
     * {@link #savedKg} from {@code previousCo2Kg} in the period before {@code period} to
     * {@code co2Kg}, 0 if they only differ by rounding errors.
     */
    public static Double savedKgFromPrevious(String period, Double previousCo2Kg, Double co2Kg) {
        Double savedKg = savedKg(period, perDay(previousCo2Kg, Periods.previous(period)), perDay(co2Kg, period));
        if (savedKg != null && Math.abs(savedKg) < ROUNDING_ERROR_KG) {
            return 0.0;
        }
        return savedKg;
    }

    /** Null if {@code co2Kg} is null. */
    public static Double perDay(Double co2Kg, String period) {
        return co2Kg != null ? co2Kg / Periods.lengthInDays(period) : null;
    }

    /**
     * Reduction from {@code previous} to {@code current} in percent: positive = reduction,
     * negative = increase. Null if either is missing or {@code previous} is not positive.
     */
    public static Double percent(Double previous, Double current) {
        if (previous == null || previous <= 0 || current == null) {
            return null;
        }
        return ((previous - current) / previous) * 100.0;
    }

    /**
     * The CO₂e saved over the days of {@code period} by emitting {@code currentPerDay}
     * rather than {@code previousPerDay}, in kg: positive = saved, negative = increase.
     * Null if either is missing; unlike {@link #percent}, {@code previousPerDay} can be 0.
     */
    public static Double savedKg(String period, Double previousPerDay, Double currentPerDay) {
        if (previousPerDay == null || currentPerDay == null) {
            return null;
        }
        return (previousPerDay - currentPerDay) * Periods.lengthInDays(period);
    }
}
