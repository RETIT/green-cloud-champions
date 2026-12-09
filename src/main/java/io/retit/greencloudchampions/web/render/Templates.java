package io.retit.greencloudchampions.web.render;

import io.quarkus.qute.CheckedTemplate;
import io.quarkus.qute.TemplateInstance;
import io.retit.greencloudchampions.web.model.MapBubble;
import io.retit.greencloudchampions.web.model.Summary;
import io.retit.greencloudchampions.web.model.TeamCard;
import io.retit.greencloudchampions.web.model.TeamListEntry;

import java.util.List;

/** The pages, in src/main/resources/templates. */
@CheckedTemplate
final class Templates {

    private Templates() {
    }

    /** @param empty whether there is nothing to show */
    static native TemplateInstance leaderboard(Layout layout, Summary summary, List<TeamCard> teams, boolean empty);

    /** @param teams all teams, then each team */
    static native TemplateInstance map(Layout layout, Summary summary, List<MapBubble> bubbles,
                                       List<TeamListEntry> teams);

    static native TemplateInstance error(Layout layout, ErrorPage error);
}
