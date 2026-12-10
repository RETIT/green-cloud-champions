package io.retit.greencloudchampions.sync;

import io.retit.greencloudchampions.achievement.AchievementEvaluation;
import io.retit.greencloudchampions.achievement.AchievementService;
import io.retit.greencloudchampions.emissions.CarbonEntry;
import io.retit.greencloudchampions.emissions.CarbonRegionEntry;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.emissions.PeriodRange;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.event.DashboardDataChanged;
import io.retit.greencloudchampions.region.RegionCatalog;
import io.retit.greencloudchampions.sync.provider.AwsCarbonProvider;
import io.retit.greencloudchampions.sync.provider.AzureCarbonProvider;
import io.retit.greencloudchampions.sync.provider.CarbonDataUnavailableException;
import io.retit.greencloudchampions.sync.provider.CarbonProvider;
import io.retit.greencloudchampions.sync.provider.GcpCarbonProvider;
import io.retit.greencloudchampions.team.CloudProject;
import io.retit.greencloudchampions.team.CloudProvider;
import io.retit.greencloudchampions.team.Team;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

@ApplicationScoped
public class CarbonSyncService {

    private static final Logger LOG = Logger.getLogger(CarbonSyncService.class);

    @Inject
    AwsCarbonProvider awsProvider;

    @Inject
    AzureCarbonProvider azureProvider;

    @Inject
    GcpCarbonProvider gcpProvider;

    @Inject
    AchievementService achievementService;

    @Inject
    Event<DashboardDataChanged> dataChanged;

    @Inject
    CarbonSyncConfig syncConfig;

    @Inject
    RegionCatalog regionCatalog;

    private final ReentrantLock syncLock = new ReentrantLock();

    /**
     * The last {@code carbon.sync.months} months, ending with the previous month, the
     * latest one the providers can have published.
     */
    public PeriodRange recentPeriods() {
        return PeriodRange.ending(Periods.toYearMonth(Periods.previous()), syncConfig.months());
    }

    public PeriodRange syncRecentPeriods() {
        PeriodRange range = recentPeriods();
        syncRange(range);
        return range;
    }

    public void syncForPeriod(String period) {
        syncRange(PeriodRange.of(Periods.toYearMonth(period)));
    }

    /**
     * Runs outside of any transaction, so that no transaction holds a database connection
     * or runs into its timeout while the provider APIs are called. Reading the teams and
     * storing each team's data use short transactions of their own.
     * <p>
     * Waits for a sync that is already running, e.g. an admin sync when the scheduled one
     * starts, as two at once would collide replacing the same regions and could both
     * evaluate a period's achievements.
     */
    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    public void syncRange(PeriodRange range) {
        if (!syncLock.tryLock()) {
            LOG.infof("Waiting for the running carbon data sync before syncing periods %s", range);
            syncLock.lock();
        }
        try {
            sync(range);
        } finally {
            syncLock.unlock();
        }
    }

    /**
     * Like {@link #syncRange}, but doesn't wait for a sync that is already running.
     *
     * @return false, without syncing, if a sync is already running
     */
    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    public boolean trySyncRange(PeriodRange range) {
        if (!syncLock.tryLock()) {
            LOG.infof("Not syncing periods %s, as a carbon data sync is already running", range);
            return false;
        }
        try {
            sync(range);
        } finally {
            syncLock.unlock();
        }
        return true;
    }

    boolean hasWaitingSync() {
        return syncLock.hasQueuedThreads();
    }

    private void sync(PeriodRange range) {
        if (!anyProviderEnabled()) {
            // Would otherwise overwrite the stored data with entries without emissions
            LOG.infof("No cloud provider enabled, skipping carbon data sync for periods %s.", range);
            return;
        }
        LOG.infof("Starting carbon data sync for periods %s", range);
        Set<String> uncatalogued = new TreeSet<>();
        try {
            for (TeamProjects team : findTeamProjects()) {
                Map<String, Map<CloudProvider, ProviderEmissions>> emissionsByPeriod = fetchTeamData(team, range);
                if (!emissionsByPeriod.isEmpty()) {
                    storeTeamData(team.teamId(), emissionsByPeriod);
                    uncatalogued.addAll(uncataloguedRegions(emissionsByPeriod));
                }
            }
            LOG.infof("Carbon data sync complete for periods %s", range);
            evaluateNewCompletePeriods(range.periods());
        } finally {
            // Also after a failure, as the teams stored before it are kept
            if (!uncatalogued.isEmpty()) {
                LOG.warnf("Regions missing from the region catalog, their emissions count as \"Region unknown\": %s",
                        String.join(", ", uncatalogued));
            }
            dataChanged.fire(new DashboardDataChanged());
        }
    }

    record TeamProjects(Long teamId, String teamName, Map<CloudProvider, List<CloudProject>> projectsByProvider) {

        List<CloudProject> projectsOf(CloudProvider provider) {
            return projectsByProvider.getOrDefault(provider, List.of());
        }
    }

    /** The projects are detached afterwards, which is fine as the providers only read their IDs. */
    @Transactional
    List<TeamProjects> findTeamProjects() {
        return Team.<Team>listAll().stream()
                .map(team -> new TeamProjects(team.id, team.name, CloudProject.findByTeam(team)
                        .stream()
                        .collect(Collectors.groupingBy(p -> p.provider))))
                .toList();
    }

    /** A provider's emissions of a team in one period, summed over the team's projects there. */
    record ProviderEmissions(double co2Kg, Map<String, Double> co2KgByRegion) {

        static ProviderEmissions sum(List<CarbonProvider.CarbonData> projects) {
            Map<String, Double> co2KgByRegion = new HashMap<>();
            projects.forEach(project -> project.co2KgByRegion()
                    .forEach((region, co2Kg) -> co2KgByRegion.merge(region, co2Kg, Double::sum)));
            return new ProviderEmissions(
                    projects.stream().mapToDouble(CarbonProvider.CarbonData::co2Kg).sum(), co2KgByRegion);
        }
    }

    /**
     * A period is left out unless every provider's data for it could be fetched, so that
     * its stored entry is kept rather than overwritten with incomplete data.
     *
     * @return the emissions by period, oldest first, of each provider the team has data from
     */
    private Map<String, Map<CloudProvider, ProviderEmissions>> fetchTeamData(TeamProjects team,
                                                                             PeriodRange range) {
        Map<CloudProvider, Map<String, ProviderEmissions>> byProvider = new EnumMap<>(CloudProvider.class);
        try {
            for (CloudProvider provider : CloudProvider.values()) {
                Map<String, ProviderEmissions> byPeriod =
                        fetchProviderData(carbonProvider(provider), team.projectsOf(provider), range);
                if (byPeriod != null) {
                    byProvider.put(provider, byPeriod);
                }
            }
        } catch (CarbonDataUnavailableException e) {
            LOG.warnf("Skipping team '%s' for periods %s, keeping its existing data: %s",
                    team.teamName(), range, e.getMessage());
            return Map.of();
        }

        Map<String, Map<CloudProvider, ProviderEmissions>> emissionsByPeriod = new LinkedHashMap<>();
        for (String period : range.periods()) {
            if (byProvider.values().stream().anyMatch(byPeriod -> !byPeriod.containsKey(period))) {
                LOG.warnf("Skipping team '%s' for period %s, keeping its existing data: "
                        + "not every provider's data could be fetched", team.teamName(), period);
                continue;
            }
            Map<CloudProvider, ProviderEmissions> inPeriod = new EnumMap<>(CloudProvider.class);
            byProvider.forEach((provider, byPeriod) -> inPeriod.put(provider, byPeriod.get(period)));
            emissionsByPeriod.put(period, inPeriod);
        }
        return emissionsByPeriod;
    }

    /** E.g. "AWS eu-central-1", for each region without a location in the {@link RegionCatalog}. */
    Set<String> uncataloguedRegions(Map<String, Map<CloudProvider, ProviderEmissions>> emissionsByPeriod) {
        Set<String> uncatalogued = new TreeSet<>();
        emissionsByPeriod.values().forEach(byProvider -> byProvider.forEach((provider, emissions) ->
                emissions.co2KgByRegion().keySet().stream()
                        .filter(code -> !Region.isGlobal(provider, code)
                                && regionCatalog.locationOf(provider, code).isEmpty())
                        .forEach(code -> uncatalogued.add(provider + " " + code))));
        return uncatalogued;
    }

    private CarbonProvider carbonProvider(CloudProvider provider) {
        return switch (provider) {
            case AWS -> awsProvider;
            case AZURE -> azureProvider;
            case GCP -> gcpProvider;
        };
    }

    /**
     * One transaction per team, so that the teams already stored are kept if a later one
     * fails, and a period's regions always match its entry.
     */
    @Transactional
    void storeTeamData(Long teamId, Map<String, Map<CloudProvider, ProviderEmissions>> emissionsByPeriod) {
        Team team = Team.findById(teamId);
        if (team == null) {
            // Deleted since the sync started
            return;
        }
        emissionsByPeriod.forEach((period, byProvider) -> {
            CarbonEntry entry = storeCarbonEntry(team, period, Emissions.ofProviders(
                    co2KgOf(byProvider, CloudProvider.AWS), co2KgOf(byProvider, CloudProvider.AZURE),
                    co2KgOf(byProvider, CloudProvider.GCP)));
            storeRegionEntries(entry, byProvider);
        });
    }

    public boolean anyProviderEnabled() {
        return awsProvider.isEnabled() || azureProvider.isEnabled() || gcpProvider.isEnabled();
    }

    /**
     * Evaluates the achievements of each of {@code periods}, oldest first, once every
     * team has data for it. Incomplete periods wait for a later sync, as rankings over
     * only some teams would be wrong and awards are never revoked. Each period is
     * evaluated only once, so revised data does not award e.g. a second Reduction
     * Champion.
     */
    @Transactional
    void evaluateNewCompletePeriods(List<String> periods) {
        List<String> evaluated = AchievementEvaluation.findEvaluatedPeriods(periods);
        List<String> complete = CarbonEntry.findCompletePeriods(periods).reversed();
        for (String period : complete) {
            if (!evaluated.contains(period)) {
                achievementService.evaluateAchievements(period);
                AchievementEvaluation.markEvaluated(period);
            }
        }
        periods.stream()
                .filter(p -> !complete.contains(p))
                .forEach(p -> LOG.infof("Data for period %s is incomplete, skipping achievement evaluation.", p));
    }

    private CarbonEntry storeCarbonEntry(Team team, String period, Emissions emissions) {
        CarbonEntry entry = CarbonEntry.findByTeamAndPeriod(team, period)
                .orElse(new CarbonEntry());
        entry.team = team;
        entry.period = period;
        emissions.copyTo(entry);
        entry.syncTimestamp = Instant.now();
        entry.persist();

        LOG.infof("Synced team '%s' for period %s: %.2f kg CO2e (AWS=%.2f, Azure=%.2f, GCP=%.2f)",
                team.name, period, emissions.totalCo2Kg(),
                emissions.awsCo2Kg(), emissions.azureCo2Kg(), emissions.gcpCo2Kg());
        return entry;
    }

    /** Replaces those stored before, so that regions without emissions any more are removed. */
    private void storeRegionEntries(CarbonEntry entry, Map<CloudProvider, ProviderEmissions> byProvider) {
        // A bulk delete, run right away, so that the inserts below don't collide with old rows
        CarbonRegionEntry.deleteByEntry(entry);
        byProvider.forEach((provider, emissions) -> emissions.co2KgByRegion().forEach((region, co2Kg) -> {
            CarbonRegionEntry regionEntry = new CarbonRegionEntry();
            regionEntry.entry = entry;
            regionEntry.provider = provider;
            regionEntry.region = region;
            regionEntry.co2Kg = co2Kg;
            regionEntry.persist();
        }));
    }

    /**
     * Null if the team has no data from the provider (disabled, or no projects there);
     * periods that could not be fetched completely are missing.
     *
     * @throws CarbonDataUnavailableException if nothing could be fetched
     */
    private Map<String, ProviderEmissions> fetchProviderData(CarbonProvider provider, List<CloudProject> projects,
                                                             PeriodRange range) {
        if (!provider.isEnabled() || projects.isEmpty()) {
            return null;
        }
        return provider.fetchCarbonData(projects, range)
                .entrySet()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> ProviderEmissions.sum(e.getValue())));
    }

    /** Null without data from the provider. */
    private static Double co2KgOf(Map<CloudProvider, ProviderEmissions> byProvider, CloudProvider provider) {
        ProviderEmissions emissions = byProvider.get(provider);
        return emissions == null ? null : emissions.co2Kg();
    }
}
