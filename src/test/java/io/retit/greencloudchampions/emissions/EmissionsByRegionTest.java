package io.retit.greencloudchampions.emissions;

import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static io.retit.greencloudchampions.team.CloudProvider.AWS;
import static io.retit.greencloudchampions.team.CloudProvider.AZURE;
import static io.retit.greencloudchampions.team.CloudProvider.GCP;
import static org.junit.jupiter.api.Assertions.assertEquals;

class EmissionsByRegionTest {

    @Test
    void of_hasTheRestOfEachProviderAsUnknown() {
        EmissionsByRegion byRegion = EmissionsByRegion.of(Emissions.ofProviders(10.0, 5.0, 0.0),
                List.of(new Region(AWS, "eu-central-1", 3), new Region(AWS, "us-east-1", 6)));

        assertEquals(List.of(new Region(AWS, "us-east-1", 6), new Region(AWS, "eu-central-1", 3)),
                byRegion.regions(), "Largest first");
        assertEquals(Map.of(AWS, 1.0, AZURE, 5.0), byRegion.unknownCo2Kg(),
                "Providers without regions, but not those without emissions, should be unknown");
    }

    @Test
    void of_withEveryRegionKnown_hasNoUnknown() {
        // As doubles, 3 × 20.2 is a few 1e-15 less than 60.6
        EmissionsByRegion byRegion = EmissionsByRegion.of(Emissions.ofProviders(60.6, null, null), List.of(
                new Region(AWS, "eu-central-1", 20.2), new Region(AWS, "us-east-1", 20.2),
                new Region(AWS, "global", 20.2)));

        assertEquals(Map.of(), byRegion.unknownCo2Kg());
    }

    @Test
    void of_leavesOutRegionsWithoutEmissions() {
        EmissionsByRegion byRegion = EmissionsByRegion.of(Emissions.ofProviders(2.0, null, null),
                List.of(new Region(AWS, "eu-central-1", 2), new Region(AWS, "us-east-1", 0)));

        assertEquals(List.of(new Region(AWS, "eu-central-1", 2)), byRegion.regions());
    }

    @Test
    void of_withoutData_isNone() {
        assertEquals(EmissionsByRegion.NONE, EmissionsByRegion.of(Emissions.NONE, List.of()));
    }

    @Test
    void sum_addsUpTheSameRegionsAndTheUnknownParts() {
        EmissionsByRegion sum = EmissionsByRegion.sum(List.of(
                EmissionsByRegion.of(Emissions.ofProviders(10.0, 5.0, null),
                        List.of(new Region(AWS, "eu-central-1", 4), new Region(AWS, "us-east-1", 6))),
                EmissionsByRegion.of(Emissions.ofProviders(3.0, null, 1.0),
                        List.of(new Region(AWS, "eu-central-1", 3), new Region(GCP, "europe-west3", 1))),
                EmissionsByRegion.NONE));

        assertEquals(List.of(new Region(AWS, "eu-central-1", 7), new Region(AWS, "us-east-1", 6),
                new Region(GCP, "europe-west3", 1)), sum.regions());
        assertEquals(Map.of(AZURE, 5.0), sum.unknownCo2Kg());
    }
}
