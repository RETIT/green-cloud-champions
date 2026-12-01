package io.retit.greencloudchampions.web;

import io.retit.greencloudchampions.event.DashboardDataChanged;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.leaderboard.LeaderboardService;
import io.retit.greencloudchampions.web.render.PageRenderer;
import io.retit.greencloudchampions.web.render.RenderedPage;
import io.retit.greencloudchampions.web.render.View;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

/**
 * Keeps the rendered pages in memory. Whenever the data changes, {@link #refresh} renders
 * the pages of the default period again and drops those of the others, which are rendered
 * at their next request. If that fails, a request tries again after a {@link Backoff}.
 */
@ApplicationScoped
public class PageService {

    private static final Logger LOG = Logger.getLogger(PageService.class);

    @Inject
    LeaderboardService leaderboardService;

    @Inject
    PageRenderer renderer;

    LongSupplier nanoTime = System::nanoTime;

    private final ReentrantLock refreshLock = new ReentrantLock();

    /** Only replaced while holding {@link #refreshLock}. */
    private volatile State state = new State(null, null);

    /**
     * @param pages   null until the first successful refresh
     * @param backoff null unless the last refresh failed, so that {@code pages} may be older
     *                than the data
     */
    private record State(PageSet pages, Backoff backoff) {

        boolean stale() {
            return backoff != null;
        }

        boolean retryDue(long now) {
            return stale() ? backoff.due(now) : pages == null;
        }

        State failed(long now) {
            return new State(pages, stale() ? backoff.next(now) : Backoff.first(now));
        }
    }

    /** Right after the commit, or without a transaction, at once, so the event's source waits for it. */
    void onDataChanged(@Observes(during = TransactionPhase.AFTER_SUCCESS) DashboardDataChanged event) {
        refresh();
    }

    /**
     * Never throws, so that it doesn't fail the change of the data. Concurrent changes
     * wait for each other here, so the last refresh sees the last commit.
     *
     * <p>Suspends any transaction of the caller, so that only committed data is rendered,
     * and as an event's transaction is still there but can't be used after its commit.
     *
     * @return whether rendering succeeded; otherwise, the previous pages are kept until a
     * request tries again
     */
    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    public boolean refresh() {
        refreshLock.lock();
        try {
            State next = refreshed(state);
            state = next;
            return !next.stale();
        } finally {
            refreshLock.unlock();
        }
    }

    private State refreshed(State previous) {
        try {
            Dashboard dashboard = leaderboardService.getDashboard(null);
            PageSet pages = new PageSet(dashboard.period(), leaderboardService.periodsWithData());
            pages.get(pages.defaultPeriod(), () -> render(dashboard, pages));
            if (previous.stale()) {
                LOG.info("Rendering the pages succeeded again.");
            }
            return new State(pages, null);
        } catch (RuntimeException e) {
            State failed = previous.failed(nanoTime.getAsLong());
            long delaySeconds = failed.backoff().delay().toSeconds();
            // Log stack trace only once, so failing retries don't flood the log
            if (previous.stale()) {
                LOG.warnf("Rendering the pages failed again, next retry in %d s: %s", delaySeconds, e);
            } else {
                LOG.errorf(e, "Rendering the pages failed, any previous ones are kept until a retry succeeds. "
                        + "Next retry in %d s.", delaySeconds);
            }
            return failed;
        }
    }

    /**
     * @param period YYYY-MM, or blank for the default period
     * @return empty if there is no data for {@code period}
     * @throws RuntimeException if the page could not be rendered
     */
    public Optional<RenderedPage> get(View view, String period) {
        // Read once, so that a page rendered during a refresh is dropped with the old set
        PageSet current = currentPages();
        String shown = period == null || period.isBlank() ? current.defaultPeriod() : period;
        if (!current.periods().contains(shown)) {
            return Optional.empty();
        }
        return Optional.of(current.get(shown,
                () -> render(leaderboardService.getDashboard(shown), current)).get(view));
    }

    /**
     * Renders the pages again if the last refresh failed, so that the dashboard recovers by
     * itself. Only one request tries at a time; the others get the previous pages, or without
     * any, an error rather than wait.
     *
     * @throws NotRenderedException if there are no pages, as rendering them failed
     */
    private PageSet currentPages() {
        if (state.retryDue(nanoTime.getAsLong()) && refreshLock.tryLock()) {
            try {
                // Re-read state after acquiring lock, as it might have changed
                if (state.retryDue(nanoTime.getAsLong())) {
                    refresh();
                }
            } finally {
                refreshLock.unlock();
            }
        }
        PageSet current = state.pages();
        if (current == null) {
            throw new NotRenderedException();
        }
        return current;
    }

    /** There are no pages, as rendering them failed, which has been logged with its cause. */
    static final class NotRenderedException extends IllegalStateException {

        NotRenderedException() {
            super("The pages could not be rendered, see the log");
        }
    }

    private Map<View, RenderedPage> render(Dashboard dashboard, PageSet pageSet) {
        return renderer.renderViews(dashboard, pageSet.defaultPeriod(), pageSet.periods());
    }
}
