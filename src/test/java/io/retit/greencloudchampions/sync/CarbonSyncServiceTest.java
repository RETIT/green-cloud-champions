package io.retit.greencloudchampions.sync;

import io.retit.greencloudchampions.achievement.Achievement;
import io.retit.greencloudchampions.achievement.AchievementEvaluation;
import io.retit.greencloudchampions.achievement.AchievementType;
import io.retit.greencloudchampions.emissions.CarbonEntry;
import io.retit.greencloudchampions.emissions.CarbonRegionEntry;
import io.retit.greencloudchampions.emissions.PeriodRange;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.sync.provider.AwsCarbonProvider;
import io.retit.greencloudchampions.sync.provider.FakeAwsProvider;
import io.retit.greencloudchampions.team.CloudProject;
import io.retit.greencloudchampions.team.CloudProvider;
import io.retit.greencloudchampions.team.Team;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** AWS is replaced by {@link FakeAwsProvider}; Azure and GCP stay disabled. */
@QuarkusTest
class CarbonSyncServiceTest {

    @Inject
    CarbonSyncService carbonSyncService;

    @Inject
    CarbonSyncConfig syncConfig;

    private static final String TEAM_ALPHA = "Team Alpha";
    private static final String TEAM_BETA = "Team Beta";
    private static final String TEAM_GAMMA = "Team Gamma";
    /** Team Beta's AWS account in sample-teams.yaml. */
    private static final String BETA_AWS_PROJECT = "234567890123";

    private FakeAwsProvider aws;
    /** The latest period the scheduled sync fetches. */
    private String period;

    @BeforeEach
    @Transactional
    void setUp() {
        Achievement.deleteAll();
        AchievementEvaluation.deleteAll();
        CarbonEntry.deleteAll();
        CarbonRegionEntry.deleteAll();

        aws = new FakeAwsProvider();
        QuarkusMock.installMockForType(aws, AwsCarbonProvider.class);
        period = Periods.previous();
    }

    @Test
    void syncRecentPeriods_storesTheConfiguredNumberOfMonths() {
        aws.co2KgByPeriod.put(period, 100.0);

        PeriodRange synced = carbonSyncService.syncRecentPeriods();

        assertEquals(Periods.window(period, syncConfig.months()), synced.periods());
        QuarkusTransaction.requiringNew().run(() -> {
            CarbonEntry entry = CarbonEntry.findByTeamAndPeriod(Team.findByName(TEAM_ALPHA), period).orElseThrow();
            assertEquals(100.0, entry.totalCo2Kg, 0.001);
            assertEquals(100.0, entry.awsCo2Kg, 0.001);
            assertNull(entry.azureCo2Kg, "Disabled provider should have no data, not 0");
            assertNull(entry.gcpCo2Kg, "Disabled provider should have no data, not 0");
            assertEquals(Team.count() * synced.months(), CarbonEntry.count("period in ?1", synced.periods()),
                    "Every team should be synced for every period");
            assertEquals(CarbonEntry.count(), CarbonEntry.count("period in ?1", synced.periods()),
                    "No other period should be synced");
        });
    }

    @Test
    void syncRecentPeriods_fetchesTheWholeRangeOfEachTeamAtOnce() {
        PeriodRange synced = carbonSyncService.syncRecentPeriods();

        long teamsWithAwsProjects = QuarkusTransaction.requiringNew().call(() ->
                CloudProject.<CloudProject>list("provider", CloudProvider.AWS).stream()
                        .map(p -> p.team.id)
                        .distinct()
                        .count());
        assertEquals(List.of(synced), aws.fetchedRanges.stream().distinct().toList(),
                "Every fetch should cover the whole range");
        assertEquals(teamsWithAwsProjects, aws.fetchedRanges.size(),
                "Each team's AWS data should be fetched with one call");
    }

    @Test
    void syncRecentPeriods_fetchesOutsideOfTransactions() {
        aws.co2KgByPeriod.put(period, 100.0);

        QuarkusTransaction.requiringNew().run(() -> carbonSyncService.syncRecentPeriods());

        assertFalse(aws.fetchedRanges.isEmpty(), "The AWS data should have been fetched");
        assertFalse(aws.fetchedInTransaction,
                "Provider APIs should not be called while a transaction holds a database connection");
        QuarkusTransaction.requiringNew().run(() -> assertEquals(100.0, CarbonEntry.findByTeamAndPeriod(
                        Team.findByName(TEAM_ALPHA), period).orElseThrow().totalCo2Kg, 0.001,
                "The data should be stored in transactions of its own"));
    }

    @Test
    void syncRecentPeriods_overwritesOlderPeriodsWithRevisedData() {
        String oldest = Periods.window(period, syncConfig.months()).getFirst();
        QuarkusTransaction.requiringNew().run(() ->
                createEntry(Team.findByName(TEAM_ALPHA), oldest, 999.0));
        aws.co2KgByPeriod.put(oldest, 100.0);

        carbonSyncService.syncRecentPeriods();

        QuarkusTransaction.requiringNew().run(() ->
                assertEquals(100.0, CarbonEntry.findByTeamAndPeriod(Team.findByName(TEAM_ALPHA), oldest)
                        .orElseThrow().totalCo2Kg, 0.001, "The revised data should replace the stored entry"));
    }

    @Test
    void syncRecentPeriods_keepsExistingDataOfFailedPeriodsOnly() {
        String older = Periods.previous(period);
        QuarkusTransaction.requiringNew().run(() -> {
            createEntry(Team.findByName(TEAM_ALPHA), older, 999.0);
            createEntry(Team.findByName(TEAM_ALPHA), period, 999.0);
        });
        aws.failingPeriods.add(older);
        aws.co2KgByPeriod.put(period, 100.0);

        carbonSyncService.syncRecentPeriods();

        QuarkusTransaction.requiringNew().run(() -> {
            Team alpha = Team.findByName(TEAM_ALPHA);
            assertEquals(999.0, CarbonEntry.findByTeamAndPeriod(alpha, older).orElseThrow().totalCo2Kg, 0.001,
                    "A failed fetch should not overwrite the stored entry");
            assertEquals(100.0, CarbonEntry.findByTeamAndPeriod(alpha, period).orElseThrow().totalCo2Kg, 0.001,
                    "The other periods should still be updated");
        });
    }

    @Test
    void syncRecentPeriods_keepsAllExistingDataOfATeamWhoseFetchFails() {
        String older = Periods.previous(period);
        QuarkusTransaction.requiringNew().run(() -> {
            createEntry(Team.findByName(TEAM_BETA), older, 999.0);
            createEntry(Team.findByName(TEAM_BETA), period, 999.0);
        });
        aws.co2KgByPeriod.put(period, 100.0);
        aws.failingProjectIds.add(BETA_AWS_PROJECT);

        carbonSyncService.syncRecentPeriods();

        QuarkusTransaction.requiringNew().run(() -> {
            Team beta = Team.findByName(TEAM_BETA);
            assertEquals(999.0, CarbonEntry.findByTeamAndPeriod(beta, older).orElseThrow().totalCo2Kg, 0.001,
                    "A failed fetch should not overwrite any stored entry of the team");
            assertEquals(999.0, CarbonEntry.findByTeamAndPeriod(beta, period).orElseThrow().totalCo2Kg, 0.001,
                    "A failed fetch should not overwrite any stored entry of the team");
            assertEquals(2, CarbonEntry.count("team", beta), "A failed fetch should not create entries");
            assertEquals(100.0, CarbonEntry.findByTeamAndPeriod(Team.findByName(TEAM_ALPHA), period)
                    .orElseThrow().totalCo2Kg, 0.001, "The other teams should still be updated");
        });
    }

    @Test
    void syncRecentPeriods_evaluatesEveryCompletePeriodOnce() {
        // 20% less every month, so that achievements are awarded
        List<String> periods = Periods.window(period, syncConfig.months());
        for (int i = 0; i < periods.size(); i++) {
            aws.co2KgByPeriod.put(periods.get(i), 1000.0 * Math.pow(0.8, i));
        }

        carbonSyncService.syncRecentPeriods();

        QuarkusTransaction.requiringNew().run(() -> {
            assertEquals(syncConfig.months(), AchievementEvaluation.count(),
                    "Every synced period should be evaluated");
            assertTrue(Achievement.count() > 0, "The reductions should be awarded");
            Achievement.deleteAll();
        });

        carbonSyncService.syncRecentPeriods();

        QuarkusTransaction.requiringNew().run(() ->
                assertEquals(0, Achievement.count(), "Evaluated periods should not be evaluated again"));
    }

    @Test
    void syncForPeriod_teamWithoutProviderDataHasNoTotal() {
        aws.co2KgByPeriod.put(period, 100.0);

        carbonSyncService.syncForPeriod(period);

        QuarkusTransaction.requiringNew().run(() -> {
            // Gamma only has Azure and GCP projects, which are disabled
            Team gamma = Team.findByName(TEAM_GAMMA);
            CarbonEntry entry = CarbonEntry.findByTeamAndPeriod(gamma, period).orElseThrow();
            assertNull(entry.totalCo2Kg, "No provider data should be no total, not 0");
        });
    }

    @Test
    void syncForPeriod_skipsWhenNoProviderIsEnabled() {
        aws.enabled = false;
        QuarkusTransaction.requiringNew().run(() ->
                createEntry(Team.findByName(TEAM_ALPHA), period, 999.0));

        carbonSyncService.syncForPeriod(period);

        QuarkusTransaction.requiringNew().run(() -> {
            assertEquals(1, CarbonEntry.count(), "No entries should be created without any provider");
            assertEquals(999.0, CarbonEntry.findByTeamAndPeriod(Team.findByName(TEAM_ALPHA), period)
                    .orElseThrow().totalCo2Kg, 0.001, "Existing data should not be overwritten");
        });
    }

    @Test
    void syncForPeriod_keepsExistingDataWhenFetchFails() {
        QuarkusTransaction.requiringNew().run(() ->
                createRegionEntry(createEntry(Team.findByName(TEAM_ALPHA), period, 999.0), "eu-central-1", 999.0));
        aws.failingPeriods.add(period);

        carbonSyncService.syncForPeriod(period);

        QuarkusTransaction.requiringNew().run(() -> {
            assertEquals(999.0, CarbonEntry.findByTeamAndPeriod(Team.findByName(TEAM_ALPHA), period)
                    .orElseThrow().totalCo2Kg, 0.001, "A failed fetch should not overwrite the stored entry");
            assertTrue(CarbonEntry.findByTeamAndPeriod(Team.findByName(TEAM_GAMMA), period).isPresent(),
                    "Teams without AWS projects should still be synced");
        });
        assertEquals(Map.of("AWS eu-central-1", 999.0), regionsOf(TEAM_ALPHA, period),
                "A failed fetch should not overwrite the stored regions");
    }

    @Test
    void syncForPeriod_storesTheRegions() {
        aws.co2KgByPeriod.put(period, 100.0);
        aws.co2KgByRegionByPeriod.put(period, Map.of("eu-central-1", 60.0, "global", 30.0));

        carbonSyncService.syncForPeriod(period);

        assertEquals(Map.of("AWS eu-central-1", 60.0, "AWS global", 30.0), regionsOf(TEAM_ALPHA, period));
        assertEquals(Map.of(), regionsOf(TEAM_GAMMA, period), "A team without AWS projects should have no regions");
    }

    @Test
    void uncataloguedRegions_areThoseWithoutALocation() {
        Map<String, Map<CloudProvider, CarbonSyncService.ProviderEmissions>> emissions = Map.of(period, Map.of(
                CloudProvider.AWS, new CarbonSyncService.ProviderEmissions(100.0,
                        Map.of("eu-central-1", 50.0, "global", 20.0, "xx-nowhere-1", 30.0))));

        assertEquals(Set.of("AWS xx-nowhere-1"), carbonSyncService.uncataloguedRegions(emissions));
    }

    @Test
    void syncForPeriod_replacesTheRegionsOfThePeriod() {
        String older = Periods.previous(period);
        QuarkusTransaction.requiringNew().run(() ->
                createRegionEntry(createEntry(Team.findByName(TEAM_ALPHA), older, 50.0), "us-east-1", 50.0));
        aws.co2KgByPeriod.put(period, 100.0);
        aws.co2KgByRegionByPeriod.put(period, Map.of("eu-central-1", 60.0, "us-east-1", 40.0));
        carbonSyncService.syncForPeriod(period);

        aws.co2KgByRegionByPeriod.put(period, Map.of("eu-central-1", 100.0));
        carbonSyncService.syncForPeriod(period);

        assertEquals(Map.of("AWS eu-central-1", 100.0), regionsOf(TEAM_ALPHA, period),
                "The regions of the latest sync should replace those stored before");
        assertEquals(Map.of("AWS us-east-1", 50.0), regionsOf(TEAM_ALPHA, older),
                "The regions of other periods should be kept");
    }

    @Test
    void syncForPeriod_evaluatesAchievementsOnceEveryTeamHasData() {
        createAlphaReduction();

        carbonSyncService.syncForPeriod(period);

        QuarkusTransaction.requiringNew().run(() ->
                assertEquals(1, Achievement.count("type", AchievementType.HIGHEST_REDUCTION),
                        "Achievements should be evaluated for a complete period"));
    }

    @Test
    void syncForPeriod_skipsAchievementsWhileThePeriodIsIncomplete() {
        // Beta gets no entry, while Alpha's reduction would be awarded
        createAlphaReduction();
        aws.failingProjectIds.add(BETA_AWS_PROJECT);

        carbonSyncService.syncForPeriod(period);

        QuarkusTransaction.requiringNew().run(() -> {
            assertTrue(CarbonEntry.findByTeamAndPeriod(Team.findByName(TEAM_ALPHA), period).isPresent(),
                    "Teams with published data should still be synced");
            assertEquals(0, Achievement.count(), "Rankings over only some teams should not be awarded");
        });
    }

    @Test
    void syncForPeriod_evaluatesAPreviouslyIncompletePeriodOnceComplete() {
        createAlphaReduction();
        aws.failingProjectIds.add(BETA_AWS_PROJECT);
        carbonSyncService.syncForPeriod(period);

        aws.failingProjectIds.clear();
        carbonSyncService.syncForPeriod(period);

        QuarkusTransaction.requiringNew().run(() ->
                assertEquals(1, Achievement.count("type", AchievementType.HIGHEST_REDUCTION),
                        "Achievements should be evaluated once the period is complete"));
    }

    @Test
    void syncForPeriod_waitsForARunningSync() throws Exception {
        aws.co2KgByPeriod.put(period, 100.0);
        aws.co2KgByRegionByPeriod.put(period, Map.of("eu-central-1", 100.0));
        HeldFetch held = holdFirstFetch();

        FutureTask<Void> first = new FutureTask<>(() -> carbonSyncService.syncForPeriod(period), null);
        FutureTask<Void> second = new FutureTask<>(() -> carbonSyncService.syncForPeriod(period), null);
        new Thread(first).start();
        try {
            await(held.started());
            new Thread(second).start();
            awaitUntil(carbonSyncService::hasWaitingSync, "A second sync should wait for the running one");
            assertEquals(1, held.fetches().get(), "Only the running sync should have fetched");

            held.release().countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        } finally {
            held.release().countDown();
        }
        assertEquals(Map.of("AWS eu-central-1", 100.0), regionsOf(TEAM_ALPHA, period));
    }

    @Test
    void trySyncRange_returnsWithoutSyncingWhileASyncIsRunning() throws Exception {
        PeriodRange range = PeriodRange.of(Periods.toYearMonth(period));
        HeldFetch held = holdFirstFetch();

        FutureTask<Void> running = new FutureTask<>(() -> carbonSyncService.syncRange(range), null);
        new Thread(running).start();
        try {
            await(held.started());
            assertFalse(assertTimeoutPreemptively(Duration.ofSeconds(10),
                    () -> carbonSyncService.trySyncRange(range)));
            assertEquals(1, held.fetches().get(), "Only the running sync should have fetched");

            held.release().countDown();
            running.get(10, TimeUnit.SECONDS);
        } finally {
            held.release().countDown();
        }
        assertTrue(carbonSyncService.trySyncRange(range), "Once the running sync is done");
    }

    /** {@code started} counts down when the first fetch starts, which then waits for {@code release}. */
    private record HeldFetch(CountDownLatch started, CountDownLatch release, AtomicInteger fetches) {}

    private HeldFetch holdFirstFetch() {
        HeldFetch held = new HeldFetch(new CountDownLatch(1), new CountDownLatch(1), new AtomicInteger());
        aws.onFetch = () -> {
            if (held.fetches().incrementAndGet() == 1) {
                held.started().countDown();
                await(held.release());
            }
        };
        return held;
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void awaitUntil(BooleanSupplier condition, String message) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, message);
            Thread.sleep(1);
        }
    }

    /** Makes {@link #period} a reduction for Alpha, from 200 to 100 kg, which is awarded once evaluated. */
    private void createAlphaReduction() {
        aws.co2KgByPeriod.put(period, 100.0);
        QuarkusTransaction.requiringNew().run(() ->
                createEntry(Team.findByName(TEAM_ALPHA), Periods.previous(period), 200.0));
    }

    private CarbonEntry createEntry(Team team, String period, Double totalCo2) {
        CarbonEntry entry = new CarbonEntry();
        entry.team = team;
        entry.period = period;
        entry.totalCo2Kg = totalCo2;
        entry.syncTimestamp = Instant.now();
        entry.persist();
        return entry;
    }

    private void createRegionEntry(CarbonEntry entry, String region, double co2Kg) {
        CarbonRegionEntry regionEntry = new CarbonRegionEntry();
        regionEntry.entry = entry;
        regionEntry.provider = CloudProvider.AWS;
        regionEntry.region = region;
        regionEntry.co2Kg = co2Kg;
        regionEntry.persist();
    }

    /** The team's stored kg by provider and region, e.g. "AWS eu-central-1". */
    private static Map<String, Double> regionsOf(String teamName, String period) {
        return QuarkusTransaction.requiringNew().call(() -> CarbonRegionEntry.<CarbonRegionEntry>list(
                        "entry.team = ?1 and entry.period = ?2", Team.findByName(teamName), period)
                .stream()
                .collect(Collectors.toMap(e -> e.provider + " " + e.region, e -> e.co2Kg)));
    }
}
