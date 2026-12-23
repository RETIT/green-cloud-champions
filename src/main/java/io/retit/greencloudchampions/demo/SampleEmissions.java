package io.retit.greencloudchampions.demo;

import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.Periods;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The latest period's emissions per provider are in kg per 30 days, and the older periods are
 * derived from them. {@code monthlyReduction} is the average reduction per month (negative =
 * growing), {@code wiggle} the frequency of the noise on top.
 */
record SampleEmissions(
        double awsLatest, double azureLatest, double gcpLatest,
        double monthlyReduction, double wiggle
) {

    /**
     * The emissions by period in consecutive {@code periods}, oldest first. In proportion to
     * the length of each month, so that the reductions, which compare daily averages, are the
     * same whichever period is the latest.
     */
    Map<String, Emissions> in(List<String> periods) {
        Map<String, Emissions> emissions = new LinkedHashMap<>();
        for (int i = 0; i < periods.size(); i++) {
            int monthsAgo = periods.size() - 1 - i;
            double factor = Math.pow(1 + monthlyReduction, monthsAgo)
                    * (1 + 0.08 * Math.sin(monthsAgo * wiggle))
                    * Periods.lengthInDays(periods.get(i)) / 30.0;
            emissions.put(periods.get(i), Emissions.ofProviders(
                    roundToOneDecimal(awsLatest * factor),
                    roundToOneDecimal(azureLatest * factor),
                    roundToOneDecimal(gcpLatest * factor)));
        }
        return emissions;
    }

    private static double roundToOneDecimal(double value) {
        return Math.round(value * 10) / 10.0;
    }
}
