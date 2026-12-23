package io.retit.greencloudchampions.web.format;

import io.retit.greencloudchampions.emissions.Periods;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Formats the values of the pages, always in English, so that they are the same for
 * everyone. Missing values are shown as {@link #EMPTY}.
 */
public final class Format {

    static final String EMPTY = "—";

    private static final DateTimeFormatter LONG_PERIOD = DateTimeFormatter.ofPattern("MMMM uuuu", Locale.ENGLISH);

    private Format() {
    }

    /** E.g. "9.9 kg", "12 kg" or "1.24 t", and "< 0.1 kg" for emissions that would read as 0.0 kg. */
    public static String co2(Double kg) {
        if (!isFinite(kg)) {
            return EMPTY;
        }
        if (kg > 0 && kg < 0.05) {
            return "< 0.1 kg";
        }
        if (Math.abs(kg) >= 999.5) {
            return number(kg / 1_000, 2) + " t";
        }
        return number(kg, Math.abs(kg) < 9.95 ? 1 : 0) + " kg";
    }

    public static String percent(Double percent) {
        return percent(percent, 1);
    }

    public static String percent(Double percent, int digits) {
        return isFinite(percent) ? number(percent, digits) + "%" : EMPTY;
    }

    /** Like {@link #percent(Double)}, but "< 0.1%" for a share that would read as 0.0%. */
    public static String share(Double percent) {
        return isFinite(percent) && percent > 0 ? percentAboveZero(percent) : percent(percent);
    }

    /**
     * E.g. "↓ 5.0%" for a reduction, "↑ 5.0%" for an increase, "< 0.50%" for a
     * {@link Trend#NEUTRAL neutral} change and "0.0%" for none.
     */
    public static String reduction(Double percent) {
        if (!isFinite(percent)) {
            return EMPTY;
        }
        if (percent == 0) {
            return percent(0.0);
        }
        return Trend.of(percent) == Trend.NEUTRAL
                ? "< " + percent(Trend.NEUTRAL_LIMIT_PERCENT, 2)
                : arrow(percent) + percent(Math.abs(percent));
    }

    /**
     * With the kg after the percent, unless unchanged: e.g. "↓ 5.0% · 12 kg", or
     * "< 0.50% · ↓ 12 kg" for a neutral change, whose percent has no arrow. Only the kg,
     * e.g. "↑ 12 kg", for an increase from 0 kg, which has no percent.
     */
    public static String reduction(Double percent, Double savedKg) {
        if (!isFinite(percent) && isFinite(savedKg)) {
            return savedKg == 0 ? percent(0.0) : arrow(savedKg) + co2(Math.abs(savedKg));
        }
        String reduction = reduction(percent);
        if (!isFinite(percent) || percent == 0 || !isFinite(savedKg)) {
            return reduction;
        }
        String kgArrow = Trend.of(percent) == Trend.NEUTRAL ? arrow(savedKg) : "";
        return reduction + " · " + kgArrow + co2(Math.abs(savedKg));
    }

    /** Formats a YYYY-MM period, e.g. as "March 2026". */
    public static String period(String period) {
        try {
            return LONG_PERIOD.format(Periods.toYearMonth(period));
        } catch (DateTimeException e) {
            return EMPTY;
        }
    }

    public static boolean isFinite(Double value) {
        return value != null && Double.isFinite(value);
    }

    public static BigDecimal round(double value, int digits) {
        return BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP);
    }

    private static String arrow(double reduction) {
        return reduction > 0 ? "↓ " : "↑ ";
    }

    private static String percentAboveZero(double percent) {
        return percent < 0.05 ? "< 0.1%" : percent(percent);
    }

    private static String number(double value, int digits) {
        return String.format(Locale.ENGLISH, "%,." + digits + "f", round(value, digits));
    }
}
