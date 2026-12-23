package io.retit.greencloudchampions.achievement;

import io.retit.greencloudchampions.achievement.AchievementRules.Award;
import io.retit.greencloudchampions.emissions.CarbonEntry;
import io.retit.greencloudchampions.emissions.Emissions;
import io.retit.greencloudchampions.emissions.Periods;
import io.retit.greencloudchampions.event.DashboardDataChanged;
import io.retit.greencloudchampions.team.Team;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Awards the achievements of a period by the {@link AchievementRules}, and the custom ones.
 * Each rule-based achievement is granted at most once per team and period, so teams can earn
 * it again in later periods.
 */
@ApplicationScoped
public class AchievementService {

    private static final Logger LOG = Logger.getLogger(AchievementService.class);

    @Inject
    Event<DashboardDataChanged> dataChanged;

    @Transactional
    public void evaluateAchievements(String period) {
        Map<Long, Map<String, Emissions>> emissionsByTeam = CarbonEntry.findUpTo(period).stream()
                .collect(Collectors.groupingBy(e -> e.team.id, LinkedHashMap::new,
                        Collectors.toMap(e -> e.period, Emissions::of)));
        List<Award> greenStreaks = Achievement.findUpTo(AchievementType.GREEN_STREAK, period).stream()
                .map(a -> new Award(a.team.id, a.type, a.period, a.threshold, a.measuredValue))
                .toList();
        AchievementRules.evaluate(period, emissionsByTeam, greenStreaks).forEach(AchievementService::grant);
    }

    /** Unless the team already has it for the period, e.g. from an earlier evaluation. */
    private static void grant(Award award) {
        Team team = Team.findById(award.teamId());
        boolean alreadyGranted = Achievement.count("team = ?1 and type = ?2 and period = ?3",
                team, award.type(), award.period()) > 0;
        if (alreadyGranted) {
            return;
        }
        Achievement achievement = Achievement.of(award);
        achievement.team = team;
        achievement.persist();
        LOG.infof("Granted achievement '%s' for period %s to team '%s'",
                achievement.title, achievement.period, team.name);
    }

    /**
     * For the current period. Unlike the rule-based achievements, any number per period.
     * Fires {@link DashboardDataChanged}.
     *
     * @return empty if there is no such team
     */
    @Transactional
    public Optional<AwardedAchievement> grantCustomAchievement(Long teamId, String title, String description,
                                                               String badgeIcon) {
        Team team = Team.findById(teamId);
        if (team == null) {
            return Optional.empty();
        }
        Achievement achievement = new Achievement();
        achievement.team = team;
        achievement.type = AchievementType.CUSTOM;
        achievement.title = title;
        achievement.description = description;
        achievement.badgeIcon = badgeIcon;
        achievement.period = Periods.current();
        achievement.persist();
        dataChanged.fire(new DashboardDataChanged());
        return Optional.of(AwardedAchievement.of(achievement));
    }
}
