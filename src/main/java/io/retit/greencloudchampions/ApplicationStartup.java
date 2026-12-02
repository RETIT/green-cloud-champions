package io.retit.greencloudchampions;

import io.retit.greencloudchampions.sync.CarbonSyncScheduler;
import io.retit.greencloudchampions.sync.CarbonSyncService;
import io.retit.greencloudchampions.team.TeamSetupService;
import io.retit.greencloudchampions.web.PageService;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

@ApplicationScoped
public class ApplicationStartup {

    private static final Logger LOG = Logger.getLogger(ApplicationStartup.class);

    @Inject
    TeamSetupService teamSetupService;

    @Inject
    CarbonSyncScheduler carbonSyncScheduler;

    @Inject
    CarbonSyncService carbonSyncService;

    @Inject
    PageService pageService;

    void onStart(@Observes StartupEvent event) {
        LOG.info("Green Cloud Champions starting up...");
        teamSetupService.initialiseTeams();

        if (carbonSyncService.anyProviderEnabled()) {
            // Blocks the startup until the recent months have been fetched
            carbonSyncScheduler.syncCarbonData();
        } else {
            LOG.info("No cloud provider enabled, skipping the initial carbon data sync.");
        }

        // Redundant after a sync, but needed without one, also for changed teams
        pageService.refresh();
        LOG.info("Application startup complete.");
    }
}
