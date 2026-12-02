package io.retit.greencloudchampions.web;

import io.retit.greencloudchampions.demo.DemoDataService;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.web.render.PageRenderer;
import io.retit.greencloudchampions.web.render.RenderedPage;
import io.retit.greencloudchampions.web.render.View;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Keeps the pages with demo data of the previous month, rendered at the first request. */
@ApplicationScoped
public class DemoPageService {

    private static final Logger LOG = Logger.getLogger(DemoPageService.class);

    @Inject
    DemoDataService demoDataService;

    @Inject
    PageRenderer renderer;

    /** Only of one period. */
    private final AtomicReference<PageSet> pages = new AtomicReference<>();

    public PageResult get(View view) {
        String period = Periods.previous();
        PageSet current = pages.updateAndGet(previous -> previous != null && previous.defaultPeriod().equals(period)
                ? previous
                : new PageSet(period, List.of()));
        try {
            Map<View, RenderedPage> byView = current.get(period,
                    () -> renderer.renderDemoViews(demoDataService.getDashboard(period)));
            return new PageResult.Found(byView.get(view));
        } catch (RuntimeException e) {
            LOG.error("Rendering the demo pages failed.", e);
            return new PageResult.Unavailable();
        }
    }
}
