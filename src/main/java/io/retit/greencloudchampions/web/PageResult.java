package io.retit.greencloudchampions.web;

import io.retit.greencloudchampions.web.render.RenderedPage;

import java.util.Objects;

/** A requested page, or why there is none. */
public sealed interface PageResult {

    record Found(RenderedPage page) implements PageResult {
        public Found {
            Objects.requireNonNull(page);
        }
    }

    /** There is no data for the requested period. */
    record NoData() implements PageResult {
    }

    /** The page could not be rendered, which has been logged with its cause. */
    record Unavailable() implements PageResult {
    }
}
