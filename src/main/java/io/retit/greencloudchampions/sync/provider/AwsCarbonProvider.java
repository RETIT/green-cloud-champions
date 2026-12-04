package io.retit.greencloudchampions.sync.provider;

import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.PeriodRange;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.team.CloudProject;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Fetches all periods of a range with a single request. Project IDs are AWS account IDs. */
@ApplicationScoped
public class AwsCarbonProvider implements CarbonProvider {

    private static final Logger LOG = Logger.getLogger(AwsCarbonProvider.class);

    @Inject
    CloudProvidersConfig config;

    @Inject
    AwsCarbonApiClient apiClient;

    @Override
    public boolean isEnabled() {
        return config.aws().enabled();
    }

    @Override
    public Map<String, List<CarbonData>> fetchCarbonData(List<CloudProject> projects, PeriodRange range) {
        if (!isEnabled()) {
            LOG.debug("AWS carbon provider is disabled; returning empty data.");
            return Map.of();
        }

        List<String> accountIds = projects.stream().map(p -> p.projectId).toList();
        Map<YearMonth, Map<String, Map<String, Double>>> metricTonsByMonth;
        try {
            LOG.infof("Fetching AWS carbon data for accounts %s, periods %s", accountIds, range);
            metricTonsByMonth = apiClient.getEstimatedEmissions(accountIds,
                    range.first(), range.last());
        } catch (Exception e) {
            throw new CarbonDataUnavailableException(String.format(
                    "Failed to fetch AWS carbon data for projects %s, periods %s: %s",
                    accountIds, range, e.getMessage()), e);
        }

        Map<String, List<CarbonData>> results = new HashMap<>();
        for (String period : range.periods()) {
            Map<String, Map<String, Double>> metricTonsByAccount =
                    metricTonsByMonth.getOrDefault(Periods.toYearMonth(period), Map.of());
            // No rows means not published yet (up to weeks after the month), not zero emissions
            List<String> unpublished = accountIds.stream()
                    .filter(accountId -> !metricTonsByAccount.containsKey(accountId))
                    .toList();
            if (!unpublished.isEmpty()) {
                LOG.warnf("No AWS carbon data published yet for accounts %s, period %s; leaving the period out",
                        unpublished, period);
                continue;
            }
            results.put(period, accountIds.stream()
                    .map(accountId -> carbonData(accountId, metricTonsByAccount.get(accountId)))
                    .toList());
        }
        return results;
    }

    /**
     * Rounds each region to the stored precision before summing them, so that the stored
     * total is the sum of the stored regions, not a few ten-thousandths of a kg off.
     */
    private static CarbonData carbonData(String accountId, Map<String, Double> metricTonsByRegion) {
        double co2Kg = 0;
        Map<String, Double> co2KgByRegion = new HashMap<>();
        for (Map.Entry<String, Double> region : metricTonsByRegion.entrySet()) {
            double regionCo2Kg = Emissions.roundAsStored(region.getValue() * 1000.0);
            co2Kg += regionCo2Kg;
            if (!region.getKey().equals(AwsCarbonApiClient.NO_REGION)) {
                co2KgByRegion.put(region.getKey(), regionCo2Kg);
            }
        }
        return new CarbonData(accountId, co2Kg, co2KgByRegion);
    }
}
