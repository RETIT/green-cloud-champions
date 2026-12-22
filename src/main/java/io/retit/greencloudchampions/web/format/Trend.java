package io.retit.greencloudchampions.web.format;

/** The direction of a reduction, also of one that rounds to 0.0%. */
public enum Trend {

    /** A reduction. */
    POSITIVE("positive", "↓ ", "📉"),

    /** An increase. */
    NEGATIVE("negative", "↑ ", "📈"),

    NEUTRAL("neutral", "", "➖");

    /**
     * Reductions calculated from equal daily averages can be off zero by floating-point
     * rounding errors, far below any real change.
     */
    private static final double ROUNDING_ERROR_PERCENT = 1e-9;

    public final String cssClass;
    public final String arrow;
    public final String icon;

    Trend(String cssClass, String arrow, String icon) {
        this.cssClass = cssClass;
        this.arrow = arrow;
        this.icon = icon;
    }

    public static Trend of(Double reductionPercent) {
        if (!Format.isFinite(reductionPercent) || Math.abs(reductionPercent) < ROUNDING_ERROR_PERCENT) {
            return NEUTRAL;
        }
        return reductionPercent > 0 ? POSITIVE : NEGATIVE;
    }
}
