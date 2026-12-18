package io.retit.greencloudchampions.api;

import io.retit.greencloudchampions.achievement.AchievementService;
import io.retit.greencloudchampions.achievement.AwardedAchievement;
import io.retit.greencloudchampions.emissions.PeriodRange;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.sync.CarbonSyncService;
import io.retit.greencloudchampions.web.PageService;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Optional;

@Path("/api/admin")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed("admin")
@Tag(name = "Admin", description = "Administrative endpoints (requires admin role)")
public class AdminResource {

    @Inject
    CarbonSyncService carbonSyncService;

    @Inject
    AchievementService achievementService;

    @Inject
    PageService pageService;

    @POST
    @Path("/sync")
    @Operation(summary = "Trigger carbon data sync",
               description = "Fetches the carbon data of the last carbon.sync.months months, ending at the "
                       + "previous month, from all enabled cloud providers. Answers 409 while another sync "
                       + "is running.")
    public Response triggerSync() {
        PeriodRange range = carbonSyncService.recentPeriods();
        if (!carbonSyncService.trySyncRange(range)) {
            return syncAlreadyRunning();
        }
        return Response.accepted()
                .entity(new MessageResponse("Sync triggered for periods: " + range))
                .build();
    }

    @POST
    @Path("/sync/{period}")
    @Operation(summary = "Trigger carbon data sync for a specific period",
               description = "Answers 409 while another sync is running.")
    public Response triggerSyncForPeriod(@PathParam("period") String period) {
        YearMonth month;
        try {
            month = Periods.toYearMonth(period);
        } catch (DateTimeParseException e) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(new MessageResponse("Invalid period format. Use YYYY-MM."))
                    .build();
        }
        if (!carbonSyncService.trySyncRange(PeriodRange.of(month))) {
            return syncAlreadyRunning();
        }
        return Response.accepted()
                .entity(new MessageResponse("Sync triggered for period: " + month))
                .build();
    }

    private static Response syncAlreadyRunning() {
        return Response.status(Response.Status.CONFLICT)
                .entity(new MessageResponse("A carbon data sync is already running. Try again once it is done."))
                .build();
    }

    @POST
    @Path("/teams/{teamId}/achievements")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Grant a custom achievement to a team",
               description = "Allows IT leadership to award a custom achievement (shoutout) to any team.")
    public Response grantAchievement(
            @PathParam("teamId") Long teamId,
            AchievementRequest request) {
        Optional<AwardedAchievement> achievement = achievementService.grantCustomAchievement(
                teamId, request.title(), request.description(), request.badgeIcon());
        if (achievement.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(new MessageResponse("Team not found: " + teamId))
                    .build();
        }
        return Response.status(Response.Status.CREATED).entity(AchievementDto.from(achievement.get())).build();
    }

    @POST
    @Path("/pages/rebuild")
    @Operation(summary = "Render the dashboard's pages again",
               description = "Happens by itself whenever the data changes and, after rendering has failed, "
                       + "at the first request 30 seconds later, doubling with every failure in a row up to "
                       + "30 minutes. This tries again right away.")
    public Response rebuildPages() {
        if (!pageService.refresh()) {
            return Response.serverError()
                    .entity(new MessageResponse("Rendering the pages failed, see the log. Any previous pages are kept."))
                    .build();
        }
        return Response.noContent().build();
    }

    /** Of a success or an error. */
    public record MessageResponse(String message) {}

    public record AchievementRequest(String title, String description, String badgeIcon) {}
}
