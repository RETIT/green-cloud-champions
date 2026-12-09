package io.retit.greencloudchampions.emissions;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import io.retit.greencloudchampions.team.CloudProvider;
import jakarta.persistence.*;

import java.util.List;

/**
 * The part of a {@link CarbonEntry}'s provider emissions in one region. The rest of the
 * provider's emissions, if any, has no known region.
 */
@Entity
@Table(name = "carbon_region_entries",
        uniqueConstraints = @UniqueConstraint(columnNames = {"carbon_entry_id", "provider", "region"}))
public class CarbonRegionEntry extends PanacheEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "carbon_entry_id", nullable = false)
    public CarbonEntry entry;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public CloudProvider provider;

    /** As the provider delivers it, e.g. eu-central-1. */
    @Column(nullable = false)
    public String region;

    @Column(name = "co2_kg", nullable = false, columnDefinition = "DECIMAL(20,4)")
    public Double co2Kg;

    public static List<CarbonRegionEntry> findByPeriod(String period) {
        return list("from CarbonRegionEntry r join fetch r.entry e where e.period = ?1", period);
    }

    public static long deleteByEntry(CarbonEntry entry) {
        return delete("entry = ?1", entry);
    }
}
