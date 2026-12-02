package io.retit.greencloudchampions.web;

import io.quarkus.arc.ClientProxy;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.retit.greencloudchampions.achievement.Achievement;
import io.retit.greencloudchampions.achievement.AchievementEvaluation;
import io.retit.greencloudchampions.emissions.CarbonEntry;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.leaderboard.Dashboard;
import io.retit.greencloudchampions.team.Team;
import io.retit.greencloudchampions.web.render.PageRenderer;
import io.retit.greencloudchampions.web.render.RenderedPage;
import io.retit.greencloudchampions.web.render.View;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class PageServiceTest {

    @Inject
    PageService pageService;

    @Inject
    PageRenderer renderer;

    /** Every team has data for this period, so it is the default one. */
    private final String period = Periods.previous();
    private final String older = Periods.previous(period);

    @BeforeEach
    void setUp() {
        QuarkusTransaction.requiringNew().run(() -> {
            Achievement.deleteAll();
            AchievementEvaluation.deleteAll();
            CarbonEntry.deleteAll();
            for (Team team : Team.<Team>listAll()) {
                createEntry(team, older, 100);
                createEntry(team, period, 200);
            }
        });
        assertTrue(pageService.refresh());
    }

    @Test
    void refresh_rendersTheDefaultPeriod() {
        for (View view : View.values()) {
            RenderedPage page = page(view, null);
            assertTrue(html(page).contains("Company CO₂e in"));
            assertSame(page, page(view, ""));
            assertSame(page, page(view, period),
                    "The default period should have the same page as without a period");
        }
        assertNotSame(page(View.LEADERBOARD, null), page(View.MAP, null));
    }

    @Test
    void get_keepsTheOldPagesUntilTheRefresh() {
        RenderedPage leaderboard = page(View.LEADERBOARD, null);
        RenderedPage olderMap = page(View.MAP, older);
        QuarkusTransaction.requiringNew().run(() -> CarbonEntry.update("totalCo2Kg = 300"));

        assertSame(leaderboard, page(View.LEADERBOARD, null));
        assertSame(olderMap, page(View.MAP, older));

        assertTrue(pageService.refresh());

        assertFalse(html(leaderboard).contains("1.20 t"));
        assertTrue(html(page(View.LEADERBOARD, null)).contains("1.20 t"),
                "4 teams with 300 kg each");
        assertTrue(html(page(View.MAP, older)).contains("1.20 t"),
                "The pages of the other periods should be dropped");
    }

    @Test
    void refresh_withoutChanges_keepsTheEtag() {
        RenderedPage before = page(View.LEADERBOARD, null);
        assertTrue(pageService.refresh());
        RenderedPage after = page(View.LEADERBOARD, null);

        assertNotSame(before, after);
        assertEquals(before.etag(), after.etag());
        assertEquals(before.gzipEtag(), after.gzipEtag());
    }

    @Test
    void refresh_thatFails_keepsTheOldPages() {
        RenderedPage leaderboard = page(View.LEADERBOARD, null);
        RenderedPage olderLeaderboard = page(View.LEADERBOARD, older);
        CountingRenderer counting = installRenderer();
        counting.failingView = View.MAP;

        assertFalse(pageService.refresh());

        assertSame(leaderboard, page(View.LEADERBOARD, null),
                "No page should be replaced, as the pages of one set belong together");
        assertSame(olderLeaderboard, page(View.LEADERBOARD, older));
    }

    @Test
    void get_rendersOtherPeriodsOnce() {
        CountingRenderer counting = installRenderer();

        RenderedPage page = page(View.LEADERBOARD, older);
        assertSame(page, page(View.LEADERBOARD, older));
        RenderedPage map = page(View.MAP, older);

        assertEquals(List.of(older, older), counting.periods, "Both views at the first request");
        assertTrue(html(page).contains("?period=" + older), "The navigation should keep the period");
        assertTrue(html(map).contains("Carbon Footprint World Map"));
    }

    @Test
    void get_thatFails_isTriedAgain() {
        CountingRenderer counting = installRenderer();
        counting.failingView = View.MAP;
        assertInstanceOf(PageResult.Unavailable.class, pageService.get(View.LEADERBOARD, older),
                "The pages of a period belong together");

        counting.failingView = null;
        assertInstanceOf(PageResult.Found.class, pageService.get(View.LEADERBOARD, older));
    }

    @Test
    void get_withoutDataForThePeriod_isEmptyAndRendersNothing() {
        CountingRenderer counting = installRenderer();

        assertInstanceOf(PageResult.NoData.class, pageService.get(View.LEADERBOARD, "1999-01"));
        assertInstanceOf(PageResult.NoData.class, pageService.get(View.LEADERBOARD, Periods.current()));
        assertInstanceOf(PageResult.NoData.class, pageService.get(View.MAP, "nonsense"));

        assertTrue(counting.periods.isEmpty());
    }

    @Test
    void withoutAnyData_thePreviousMonthIsTheDefault() {
        QuarkusTransaction.requiringNew().run(() -> CarbonEntry.deleteAll());
        assertTrue(pageService.refresh());

        String html = html(page(View.LEADERBOARD, null));
        assertTrue(html.contains("No leaderboard data available"));
        assertTrue(html.contains("href=\"/demo\""));
        assertSame(page(View.LEADERBOARD, null), page(View.LEADERBOARD, Periods.previous()));
        assertInstanceOf(PageResult.NoData.class, pageService.get(View.LEADERBOARD, older));
    }

    @Test
    void withoutOidc_hasNoLogoutLink() {
        assertFalse(html(page(View.LEADERBOARD, null)).contains("/logout"));
    }

    private RenderedPage page(View view, String period) {
        return assertInstanceOf(PageResult.Found.class, pageService.get(view, period)).page();
    }

    private CountingRenderer installRenderer() {
        CountingRenderer countingRenderer = new CountingRenderer(ClientProxy.unwrap(renderer));
        QuarkusMock.installMockForType(countingRenderer, PageRenderer.class);
        return countingRenderer;
    }

    private static String html(RenderedPage page) {
        return new String(page.html(), StandardCharsets.UTF_8);
    }

    private static void createEntry(Team team, String period, double totalCo2Kg) {
        CarbonEntry entry = new CarbonEntry();
        entry.team = team;
        entry.period = period;
        entry.totalCo2Kg = totalCo2Kg;
        entry.persist();
    }

    /** Records the rendered periods, and fails for {@link #failingView}. */
    static class CountingRenderer extends PageRenderer {

        final List<String> periods = new ArrayList<>();
        View failingView;

        private final PageRenderer delegate;

        CountingRenderer(PageRenderer delegate) {
            this.delegate = delegate;
        }

        @Override
        public RenderedPage render(View view, Dashboard dashboard, String defaultPeriod, List<String> options) {
            if (view == failingView) {
                throw new IllegalStateException("Failed to render " + view);
            }
            periods.add(dashboard.period());
            return delegate.render(view, dashboard, defaultPeriod, options);
        }
    }
}
