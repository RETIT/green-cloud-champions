package io.retit.greencloudchampions.web.format;

/** Whether a reduction is good, bad or too small to matter. */
public enum Trend {

    /** A reduction. */
    POSITIVE("positive", "📉"),

    /** An increase. */
    NEGATIVE("negative", "📈"),

    /** A change below {@link #NEUTRAL_LIMIT_PERCENT} in either direction, or an unknown one. */
    NEUTRAL("neutral", "➖");

    static final double NEUTRAL_LIMIT_PERCENT = 0.5;

    public final String cssClass;
    public final String icon;

    Trend(String cssClass, String icon) {
        this.cssClass = cssClass;
        this.icon = icon;
    }

    public static Trend of(Double reductionPercent) {
        if (!Format.isFinite(reductionPercent) || Math.abs(reductionPercent) < NEUTRAL_LIMIT_PERCENT) {
            return NEUTRAL;
        }
        return reductionPercent > 0 ? POSITIVE : NEGATIVE;
    }
}
