package io.retit.greencloudchampions.web;

import io.quarkus.test.junit.QuarkusTest;
import io.retit.greencloudchampions.web.render.RenderedPage;
import io.retit.greencloudchampions.web.render.View;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class DemoPageServiceTest {

    @Inject
    DemoPageService demoPageService;

    @Test
    void get_isRenderedOnce() {
        RenderedPage demo = page(View.LEADERBOARD);

        assertSame(demo, page(View.LEADERBOARD));
        assertTrue(new String(demo.html(), StandardCharsets.UTF_8).contains("Demo data:"));
    }

    @Test
    void map_hasADotPerLocationWithEmissions_largestFirst() {
        String html = new String(page(View.MAP).html(), StandardCharsets.UTF_8);

        List<MatchResult> dots = Pattern.compile(
                        "<circle class=\"map-dot\" data-location=\"([^\"]+)\" cx=\"[^\"]+\" cy=\"[^\"]+\" r=\"([^\"]+)\">")
                .matcher(html).results().toList();

        List<String> locations = dots.stream().map(dot -> dot.group(1)).toList();
        assertEquals(Set.of("frankfurt", "sweden", "netherlands", "virginia", "pacific-northwest", "iowa", "tokyo",
                        "singapore", "sydney", "dublin", "sao-paulo", "mumbai", "ohio", "london", "belgium"),
                Set.copyOf(locations));
        assertEquals(locations.size(), Set.copyOf(locations).size(), "One dot per location");
        List<Double> radii = dots.stream().map(dot -> Double.parseDouble(dot.group(2))).toList();
        assertEquals(radii.stream().sorted((a, b) -> Double.compare(b, a)).toList(), radii, "Largest first");
        assertTrue(radii.getLast() >= 3, "The minimum size");
        assertTrue(html.contains("<span class=\"map-caption\">All teams</span>"), html);
    }

    private RenderedPage page(View view) {
        return assertInstanceOf(PageResult.Found.class, demoPageService.get(view)).page();
    }
}
