package io.retit.greencloudchampions.web;

import io.retit.greencloudchampions.demo.DemoDataService;
import io.retit.greencloudchampions.emissions.Periods;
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

import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Keeps the rendered pages in memory. Whenever the data changes, {@link #refresh} renders
 * the pages of the default period again and drops those of the others, which are rendered
 * at their next request. If that fails, a request tries again after {@link #MIN_RETRY_DELAY},
 * which doubles with every failure in a row up to {@link #MAX_RETRY_DELAY}.
 */
@ApplicationScoped
public class PageService {

    private static final Logger LOG = Logger.getLogger(PageService.class);

    /** How long after a first failed refresh requests get the previous pages before trying again. */
    static final Duration MIN_RETRY_DELAY = Duration.ofSeconds(30);

    static final Duration MAX_RETRY_DELAY = Duration.ofMinutes(30);

    @Inject
    LeaderboardService leaderboardService;

    @Inject
    DemoDataService demoDataService;

    @Inject
    PageRenderer renderer;

    LongSupplier nanoTime = System::nanoTime;

    private final ReentrantLock refreshLock = new ReentrantLock();

    /** Null until the first successful refresh. */
    private volatile PageSet pages;

    /** Whether the last refresh failed, so that the pages may be older than the data. */
    private volatile boolean stale;

    /** In nanoseconds, only accessed while holding {@link #refreshLock}. */
    private long retryDelay;

    /** By {@link #nanoTime}. */
    private volatile long retryAt;

    /** Only of one period, null until the first request. */
    private volatile PageSet demoPages;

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
            Dashboard dashboard = leaderboardService.getDashboard(null);
            PageSet refreshed = new PageSet(dashboard.period(), leaderboardService.periodsWithData());
            refreshed.get(refreshed.defaultPeriod(), () -> render(dashboard, refreshed));
            pages = refreshed;
            if (stale) {
                stale = false;
                LOG.info("Rendering the pages succeeded again.");
            }
            return true;
        } catch (RuntimeException e) {
            retryDelay = stale ? Math.min(2 * retryDelay, MAX_RETRY_DELAY.toNanos()) : MIN_RETRY_DELAY.toNanos();
            long delaySeconds = Duration.ofNanos(retryDelay).toSeconds();
            // Log stack trace only once, so failing retries don't flood the log
            if (stale) {
                LOG.warnf("Rendering the pages failed again, next retry in %d s: %s", delaySeconds, e);
            } else {
                LOG.errorf(e, "Rendering the pages failed, any previous ones are kept until a retry succeeds. "
                        + "Next retry in %d s.", delaySeconds);
            }
            retryAt = nanoTime.getAsLong() + retryDelay;
            // Written last, so that a request that sees it also sees retryAt
            stale = true;
            return false;
        } finally {
            refreshLock.unlock();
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
        if (retryDue() && refreshLock.tryLock()) {
            try {
                // Re-read state after acquiring lock, as it might have changed
                if (retryDue()) {
                    refresh();
                }
            } finally {
                refreshLock.unlock();
            }
        }
        PageSet current = pages;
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

    private boolean retryDue() {
        // Compared by subtraction, as nanoTime may overflow
        return stale ? nanoTime.getAsLong() - retryAt >= 0 : pages == null;
    }

    /** The page with demo data of the previous month, rendered at the first request. */
    public RenderedPage getDemo(View view) {
        String period = Periods.previous();
        PageSet current = demoPages;
        if (current == null || !current.defaultPeriod().equals(period)) {
            current = new PageSet(period, List.of());
            demoPages = current;
        }
        return current.get(period, () -> {
            Dashboard dashboard = demoDataService.getDashboard(period);
            return renderViews(v -> renderer.renderDemo(v, dashboard));
        }).get(view);
    }

    private Map<View, RenderedPage> render(Dashboard dashboard, PageSet pageSet) {
        return renderViews(view -> renderer.render(view, dashboard, pageSet.defaultPeriod(), pageSet.periods()));
    }

    /** The page of every view; if one fails, none is kept. */
    private static Map<View, RenderedPage> renderViews(Function<View, RenderedPage> render) {
        Map<View, RenderedPage> rendered = new EnumMap<>(View.class);
        for (View view : View.values()) {
            rendered.put(view, render.apply(view));
        }
        return rendered;
    }
}
