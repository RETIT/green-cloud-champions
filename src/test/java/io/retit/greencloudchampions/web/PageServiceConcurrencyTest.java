package io.retit.greencloudchampions.web;

import io.retit.greencloudchampions.leaderboard.CompanySummary;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.Leaderboard;
import io.retit.greencloudchampions.leaderboard.LeaderboardService;
import io.retit.greencloudchampions.web.render.PageRenderer;
import io.retit.greencloudchampions.web.render.RenderedPage;
import io.retit.greencloudchampions.web.render.View;
import jakarta.ws.rs.core.EntityTag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests {@link PageService} with requests and changes of the data at the same time, and its
 * recovery if rendering the pages fails.
 */
@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class PageServiceConcurrencyTest {

    private static final String NEWER = "2026-04";
    private static final String PERIOD = "2026-03";
    private static final String OLDER = "2026-02";

    private final PageService pageService = new PageService();
    private final FakeLeaderboardService data = new FakeLeaderboardService();
    private final AtomicLong nanoTime = new AtomicLong();
    private final ExecutorService executor = Executors.newCachedThreadPool();

    @BeforeEach
    void setUp() {
        pageService.leaderboardService = data;
        pageService.renderer = new FakeRenderer();
        pageService.nanoTime = nanoTime::get;
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    // -------------------------------------------------------------------------
    // Changes and requests at the same time
    // -------------------------------------------------------------------------

    @Test
    void concurrentRefreshes_endWithTheLastCommit() throws Exception {
        assertTrue(pageService.refresh());
        Pause firstRead = data.pauseNextRead();
        Future<Boolean> first = executor.submit(pageService::refresh);
        firstRead.awaitReached();

        // Committed after the first refresh has read the data
        data.version = 2;
        FutureTask<Boolean> second = new FutureTask<>(pageService::refresh);
        Thread secondThread = Thread.ofPlatform().start(second);
        awaitWaitingOrTerminated(secondThread);
        firstRead.end();

        assertTrue(first.get());
        assertTrue(second.get());
        assertEquals("2", versionOf(View.LEADERBOARD, null), "The first refresh should not overwrite the second");
        assertEquals("2", versionOf(View.MAP, null));
    }

    @Test
    void pageRenderedDuringARefresh_isDroppedWithTheOldPages() throws Exception {
        assertTrue(pageService.refresh());
        Pause read = data.pauseNextRead();
        Future<String> request = executor.submit(() -> versionOf(View.LEADERBOARD, OLDER));
        read.awaitReached();

        data.version = 2;
        assertTrue(pageService.refresh());
        read.end();

        assertEquals("1", request.get(), "The request has read the data before the change");
        assertEquals("2", versionOf(View.LEADERBOARD, OLDER), "The outdated page should not be kept");
    }

    @Test
    void requestsDuringARefresh_getTheOldPagesWithoutWaiting() throws Exception {
        assertTrue(pageService.refresh());
        assertEquals("1", versionOf(View.MAP, OLDER));
        data.version = 2;
        Pause read = data.pauseNextRead();
        Future<Boolean> refresh = executor.submit(pageService::refresh);
        read.awaitReached();

        assertEquals("1", versionOf(View.LEADERBOARD, null));
        assertEquals("1", versionOf(View.MAP, OLDER));

        read.end();
        assertTrue(refresh.get());
        assertEquals("2", versionOf(View.LEADERBOARD, null));
        assertEquals("2", versionOf(View.MAP, OLDER));
    }

    @Test
    void viewsOfAPeriod_showTheSameData() {
        assertTrue(pageService.refresh());
        data.reads.set(0);
        assertEquals("1", versionOf(View.LEADERBOARD, OLDER));

        // Committed between the requests, before its refresh
        data.version = 2;

        assertEquals("1", versionOf(View.MAP, OLDER), "Both views should be rendered from the same read");
        assertEquals(1, data.reads.get());
    }

    @Test
    void concurrentRequestsForTheSamePage_renderItOnce() throws Exception {
        assertTrue(pageService.refresh());
        data.reads.set(0);
        assertAllTheSame(requestsDuringTheFirstRead(() -> page(View.LEADERBOARD, OLDER)));
        assertEquals(1, data.reads.get());
    }

    // -------------------------------------------------------------------------
    // Recovery from a failure at startup
    // -------------------------------------------------------------------------

    @Test
    void firstRequestAfterAFailedStart_rendersThePages() {
        failRefresh();
        afterTheFirstRetryDelay();

        RenderedPage page = page(View.LEADERBOARD, null);

        assertSame(page, page(View.LEADERBOARD, PERIOD));
        assertEquals("1", versionOf(View.MAP, null));
        assertEquals(2, data.reads.get(), "The pages should be rendered once after the failure");
    }

    @Test
    void whileRenderingFails_requestsTryAgainOncePerRetryDelay() {
        data.failing = true;
        assertThrows(IllegalStateException.class, () -> page(View.LEADERBOARD, null));
        assertThrows(IllegalStateException.class, () -> page(View.LEADERBOARD, null));
        assertEquals(1, data.reads.get(), "Within the retry delay, requests should not try again");

        afterTheFirstRetryDelay();
        assertThrows(IllegalStateException.class, () -> page(View.LEADERBOARD, null));
        assertEquals(2, data.reads.get());
    }

    @Test
    void requestsDuringTheRetryAfterAFailedStart_getAnErrorWithoutWaiting() throws Exception {
        failRefresh();
        afterTheFirstRetryDelay();

        List<FutureTask<RenderedPage>> requests = requestsDuringTheFirstRead(() -> page(View.LEADERBOARD, null));

        assertEquals("1", requests.getFirst().get().etag().getValue());
        for (FutureTask<RenderedPage> request : requests.subList(1, requests.size())) {
            ExecutionException e = assertThrows(ExecutionException.class, request::get);
            assertInstanceOf(PageService.NotRenderedException.class, e.getCause());
        }
        assertEquals(2, data.reads.get(), "The others should not try again");
    }

    @Test
    void concurrentFirstRequests_tryOnceIfItFails() throws Exception {
        data.failing = true;
        for (FutureTask<RenderedPage> request : requestsDuringTheFirstRead(() -> page(View.LEADERBOARD, null))) {
            ExecutionException e = assertThrows(ExecutionException.class, request::get);
            assertInstanceOf(IllegalStateException.class, e.getCause());
        }
        assertEquals(1, data.reads.get(), "The others should not try again");
    }

    // -------------------------------------------------------------------------
    // Retries after a failed refresh
    // -------------------------------------------------------------------------

    @Test
    void failedRefresh_isTriedAgainByTheFirstRequestAfterTheRetryDelay() {
        assertTrue(pageService.refresh());
        data.version = 2;
        failRefresh();
        data.reads.set(0);

        assertEquals("1", versionOf(View.LEADERBOARD, null), "Within the retry delay, the previous pages are kept");
        assertEquals(0, data.reads.get());

        afterTheFirstRetryDelay();
        assertEquals("2", versionOf(View.LEADERBOARD, null));
        assertEquals("2", versionOf(View.MAP, null));
        assertEquals(1, data.reads.get(), "Once it succeeded, requests should not try again");
    }

    @Test
    void failingRetry_keepsThePreviousPagesUntilTheNextRetry() {
        assertTrue(pageService.refresh());
        data.version = 2;
        data.failing = true;
        assertFalse(pageService.refresh());
        afterTheFirstRetryDelay();
        data.reads.set(0);

        assertEquals("1", versionOf(View.LEADERBOARD, null));
        assertEquals("1", versionOf(View.MAP, null));

        assertEquals(1, data.reads.get());
    }

    @Test
    void newPeriod_isFoundOnceTheRetrySucceeds() {
        assertTrue(pageService.refresh());
        data.periods = List.of(NEWER, PERIOD, OLDER);
        failRefresh();
        assertTrue(pageService.get(View.LEADERBOARD, NEWER).isEmpty(), "The previous pages don't have it");

        afterTheFirstRetryDelay();

        assertTrue(pageService.get(View.LEADERBOARD, NEWER).isPresent());
    }

    @Test
    void requestsDuringARetry_getThePreviousPagesWithoutWaiting() throws Exception {
        assertTrue(pageService.refresh());
        data.version = 2;
        failRefresh();
        afterTheFirstRetryDelay();
        Pause read = data.pauseNextRead();
        Future<String> retrying = executor.submit(() -> versionOf(View.LEADERBOARD, null));
        read.awaitReached();

        assertEquals("1", versionOf(View.MAP, null));

        read.end();
        assertEquals("2", retrying.get(), "The request that tries again should get the new pages");
    }

    // -------------------------------------------------------------------------
    // Delay between retries
    // -------------------------------------------------------------------------

    @Test
    void retryDelay_doublesWithEveryFailureInARow() {
        assertTrue(pageService.refresh());
        data.failing = true;
        assertFalse(pageService.refresh());

        afterTheFirstRetryDelay();
        assertTrue(requestTriesAgain());

        afterTheFirstRetryDelay();
        assertFalse(requestTriesAgain(), "After the second failure, the delay should be doubled");
        afterTheFirstRetryDelay();
        assertTrue(requestTriesAgain());
    }

    @Test
    void retryDelay_growsUpToTheMaximum() {
        assertTrue(pageService.refresh());
        data.failing = true;
        for (int i = 0; i < 10; i++) {
            assertFalse(pageService.refresh());
        }

        after(PageService.MAX_RETRY_DELAY.minusNanos(1));
        assertFalse(requestTriesAgain());
        after(Duration.ofNanos(1));
        assertTrue(requestTriesAgain());
    }

    @Test
    void retryDelay_startsAgainAfterASuccess() {
        assertTrue(pageService.refresh());
        data.failing = true;
        assertFalse(pageService.refresh());
        assertFalse(pageService.refresh());
        data.failing = false;
        assertTrue(pageService.refresh());

        data.failing = true;
        assertFalse(pageService.refresh());
        afterTheFirstRetryDelay();

        assertTrue(requestTriesAgain());
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private RenderedPage page(View view, String period) {
        return pageService.get(view, period).orElseThrow();
    }

    /** The version of the data a page shows. */
    private String versionOf(View view, String period) {
        return page(view, period).etag().getValue();
    }

    private void failRefresh() {
        data.failing = true;
        assertFalse(pageService.refresh());
        data.failing = false;
    }

    private void afterTheFirstRetryDelay() {
        after(PageService.MIN_RETRY_DELAY);
    }

    private void after(Duration duration) {
        nanoTime.addAndGet(duration.toNanos());
    }

    /** With previous pages, so that a failed retry doesn't throw. */
    private boolean requestTriesAgain() {
        int reads = data.reads.get();
        versionOf(View.LEADERBOARD, null);
        return data.reads.get() > reads;
    }

    /**
     * Sends several requests, of which the others arrive while the first one reads the data.
     *
     * @return the requests, all done
     */
    private List<FutureTask<RenderedPage>> requestsDuringTheFirstRead(Callable<RenderedPage> request)
            throws Exception {
        Pause read = data.pauseNextRead();
        List<FutureTask<RenderedPage>> requests = new ArrayList<>();
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            FutureTask<RenderedPage> task = new FutureTask<>(request);
            requests.add(task);
            threads.add(Thread.ofPlatform().start(task));
            if (i == 0) {
                read.awaitReached();
            }
        }
        for (Thread thread : threads.subList(1, threads.size())) {
            awaitWaitingOrTerminated(thread);
        }
        read.end();
        for (Thread thread : threads) {
            thread.join();
        }
        return requests;
    }

    private static void assertAllTheSame(List<FutureTask<RenderedPage>> requests) throws Exception {
        RenderedPage first = requests.getFirst().get();
        for (FutureTask<RenderedPage> request : requests) {
            assertSame(first, request.get());
        }
    }

    /** Until the thread waits for a lock, or without one, is done. */
    private static void awaitWaitingOrTerminated(Thread thread) throws InterruptedException {
        Set<Thread.State> states = Set.of(Thread.State.BLOCKED, Thread.State.WAITING, Thread.State.TERMINATED);
        while (!states.contains(thread.getState())) {
            Thread.sleep(1);
        }
    }

    /** Holds up a read after it got the data. */
    private static class Pause {

        private final CountDownLatch reached = new CountDownLatch(1);
        private final CountDownLatch ended = new CountDownLatch(1);

        void awaitReached() throws InterruptedException {
            assertTrue(reached.await(10, TimeUnit.SECONDS));
        }

        void end() {
            ended.countDown();
        }

        private void hold() {
            reached.countDown();
            try {
                assertTrue(ended.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** Returns the version of the data as the total. */
    private static class FakeLeaderboardService extends LeaderboardService {

        final AtomicInteger reads = new AtomicInteger();
        volatile int version = 1;
        volatile boolean failing;
        volatile List<String> periods = List.of(PERIOD, OLDER);

        private final AtomicReference<Pause> nextPause = new AtomicReference<>();

        Pause pauseNextRead() {
            Pause pause = new Pause();
            nextPause.set(pause);
            return pause;
        }

        @Override
        public Dashboard getDashboard(String period) {
            reads.incrementAndGet();
            String shown = period != null ? period : PERIOD;
            CompanySummary summary = new CompanySummary(shown, version, null, null, 0, List.of());
            Pause pause = nextPause.getAndSet(null);
            if (pause != null) {
                pause.hold();
            }
            if (failing) {
                throw new IllegalStateException("Database unavailable");
            }
            return new Dashboard(summary, new Leaderboard(shown, List.of()));
        }

        @Override
        public List<String> periodsWithData() {
            return periods;
        }
    }

    /** Renders the version of the data as the ETag. */
    private static class FakeRenderer extends PageRenderer {

        @Override
        public RenderedPage render(View view, Dashboard dashboard, String defaultPeriod, List<String> periods) {
            EntityTag version = new EntityTag(String.valueOf((int) dashboard.summary().totalCo2Kg()));
            return new RenderedPage(new byte[0], version, new byte[0], version);
        }
    }
}
