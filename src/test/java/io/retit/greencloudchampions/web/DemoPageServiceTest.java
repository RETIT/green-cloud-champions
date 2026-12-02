package io.retit.greencloudchampions.web;

import io.quarkus.test.junit.QuarkusTest;
import io.retit.greencloudchampions.web.render.RenderedPage;
import io.retit.greencloudchampions.web.render.View;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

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

    private RenderedPage page(View view) {
        return assertInstanceOf(PageResult.Found.class, demoPageService.get(view)).page();
    }
}
