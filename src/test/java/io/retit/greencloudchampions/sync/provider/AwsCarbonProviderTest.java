package io.retit.greencloudchampions.sync.provider;

import io.retit.greencloudchampions.emissions.PeriodRange;
import io.retit.greencloudchampions.sync.provider.CarbonProvider.CarbonData;
import io.retit.greencloudchampions.team.CloudProject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AwsCarbonProviderTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 8);
    private static final String PERIOD = "2026-08";
    private static final String ACCOUNT_A = "111111111111";
    private static final String ACCOUNT_B = "222222222222";

    /** What the API client returns: metric tons by month, account ID and region. */
    private final Map<YearMonth, Map<String, Map<String, Double>>> metricTonsByMonth = new HashMap<>();
    private AwsCarbonProvider provider;

    @BeforeEach
    void setUp() {
        provider = new AwsCarbonProvider() {
            @Override
            public boolean isEnabled() {
                return true;
            }
        };
        provider.apiClient = new AwsCarbonApiClient() {
            @Override
            public Map<YearMonth, Map<String, Map<String, Double>>> getEstimatedEmissions(
                    List<String> accountIds, YearMonth first, YearMonth last) {
                return metricTonsByMonth;
            }
        };
    }

    @Test
    void fetchCarbonData_splitsEachAccountByRegion() {
        metricTonsByMonth.put(MONTH, Map.of(
                ACCOUNT_A, Map.of("eu-central-1", 0.06, "global", 0.004),
                ACCOUNT_B, Map.of("us-east-1", 0.02)));

        assertEquals(Map.of(PERIOD, List.of(
                        new CarbonData(ACCOUNT_A, 64.0, Map.of("eu-central-1", 60.0, "global", 4.0)),
                        new CarbonData(ACCOUNT_B, 20.0, Map.of("us-east-1", 20.0)))),
                fetch(ACCOUNT_A, ACCOUNT_B));
    }

    @Test
    void fetchCarbonData_countsEmissionsWithoutRegionOnlyInTheTotal() {
        metricTonsByMonth.put(MONTH, Map.of(
                ACCOUNT_A, Map.of("eu-central-1", 0.06, AwsCarbonApiClient.NO_REGION, 0.01)));

        assertEquals(Map.of(PERIOD, List.of(new CarbonData(ACCOUNT_A, 70.0, Map.of("eu-central-1", 60.0)))),
                fetch(ACCOUNT_A));
    }

    @Test
    void fetchCarbonData_roundsEachRegionBeforeSummingThem() {
        metricTonsByMonth.put(MONTH, Map.of(
                ACCOUNT_A, Map.of("eu-central-1", 0.00000006, "eu-west-1", 0.00000006)));

        CarbonData data = fetch(ACCOUNT_A).get(PERIOD).getFirst();

        assertEquals(Map.of("eu-central-1", 0.0001, "eu-west-1", 0.0001), data.co2KgByRegion());
        assertEquals(0.0002, data.co2Kg(), "The sum of the rounded regions, not 0.00012 kg rounded to 0.0001");
    }

    @Test
    void fetchCarbonData_leavesOutAPeriodWithoutDataOfEveryAccount() {
        metricTonsByMonth.put(MONTH, Map.of(ACCOUNT_A, Map.of("eu-central-1", 0.06)));

        assertEquals(Map.of(), fetch(ACCOUNT_A, ACCOUNT_B));
    }

    private Map<String, List<CarbonData>> fetch(String... accountIds) {
        List<CloudProject> projects = Arrays.stream(accountIds)
                .map(accountId -> {
                    CloudProject project = new CloudProject();
                    project.projectId = accountId;
                    return project;
                })
                .toList();
        return provider.fetchCarbonData(projects, PeriodRange.of(MONTH));
    }
}
