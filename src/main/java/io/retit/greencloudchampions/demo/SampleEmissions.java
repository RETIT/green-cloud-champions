package io.retit.greencloudchampions.demo;

import io.retit.greencloudchampions.emissions.Emissions;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * {@code monthlyReduction} is the average reduction per month (negative = growing),
 * {@code wiggle} the frequency of the noise on top. The older periods are derived from
 * the latest one's emissions per provider.
 */
record SampleEmissions(
        double awsLatest, double azureLatest, double gcpLatest,
        double monthlyReduction, double wiggle
) {

    /** Seeded with the team name, so that a team always gets the same values. */
    static SampleEmissions of(String teamName) {
        Random random = new Random(teamName.hashCode());
        double aws   = latestCo2Kg(random);
        double azure = latestCo2Kg(random);
        double gcp   = latestCo2Kg(random);
        double monthlyReduction = between(random, -0.015, 0.05);
        double wiggle = between(random, 0.8, 2.5);
        return new SampleEmissions(aws, azure, gcp, monthlyReduction, wiggle);
    }

    private static double latestCo2Kg(Random random) {
        return roundToOneDecimal(between(random, 40, 220));
    }

    private static double between(Random random, double min, double max) {
        return min + random.nextDouble() * (max - min);
    }

    /** The emissions by period in consecutive {@code periods}, oldest first. */
    Map<String, Emissions> in(List<String> periods) {
        Map<String, Emissions> emissions = new LinkedHashMap<>();
        for (int i = 0; i < periods.size(); i++) {
            int monthsAgo = periods.size() - 1 - i;
            double factor = Math.pow(1 + monthlyReduction, monthsAgo)
                    * (1 + 0.08 * Math.sin(monthsAgo * wiggle));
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
