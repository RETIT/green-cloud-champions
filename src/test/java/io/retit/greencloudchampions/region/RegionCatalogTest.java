package io.retit.greencloudchampions.region;

import io.retit.greencloudchampions.demo.DemoDataService;
import io.retit.greencloudchampions.emissions.EmissionsByRegion.Region;
import io.retit.greencloudchampions.region.BaseMap.Point;
import io.retit.greencloudchampions.team.CloudProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class RegionCatalogTest {

    private static final RegionCatalog CATALOG = new RegionCatalog();

    /** The base map is simplified, with whole numbers as coordinates. */
    private static final double TOLERANCE = 1.5;

    @ParameterizedTest
    @CsvSource(textBlock = """
            Cape Agulhas,         -34.83,   20.01
            Cabo da Roca,          38.78,   -9.50
            Kanyakumari,            8.08,   77.54
            Cape York,            -10.69,  142.53
            Cape Prince of Wales,  65.60, -168.10
            Cape Spear,            47.52,  -52.62
            Cape Farewell,         59.77,  -43.90
            """)
    void projection_placesCapesOnTheCoastOfTheBaseMap(String cape, double lat, double lon) {
        Point projected = CATALOG.baseMap().project(lat, lon);

        double distance = vertices(CATALOG.baseMap().land()).stream()
                .mapToDouble(vertex -> Math.hypot(vertex.x() - projected.x(), vertex.y() - projected.y()))
                .min()
                .orElseThrow();
        assertTrue(distance <= TOLERANCE, cape + " is " + distance + " away from the coast at " + projected);
    }

    @Test
    void everyRegion_belongsToTheLocationThatListsIt() {
        for (Location location : CATALOG.locations()) {
            location.regions().forEach((provider, codes) -> codes.forEach(code ->
                    assertEquals(Optional.of(location), CATALOG.locationOf(provider, code), provider + " " + code)));
        }
    }

    @Test
    void everyLocation_isOnTheMap() {
        String[] viewBox = CATALOG.baseMap().viewBox().split(" ");
        double minX = Double.parseDouble(viewBox[0]);
        double minY = Double.parseDouble(viewBox[1]);
        for (Location location : CATALOG.locations()) {
            Point position = location.position();
            assertTrue(position.x() >= minX && position.x() <= minX + Double.parseDouble(viewBox[2])
                    && position.y() >= minY && position.y() <= minY + Double.parseDouble(viewBox[3]),
                    location.id() + " at " + position);
        }
    }

    @Test
    void nearbyRegionsOfDifferentProviders_shareALocation() {
        Location frankfurt = CATALOG.locationOf(CloudProvider.AWS, "eu-central-1").orElseThrow();

        assertEquals("Frankfurt", frankfurt.name());
        assertEquals(Optional.of(frankfurt), CATALOG.locationOf(CloudProvider.AZURE, "germanywestcentral"));
        assertEquals(Optional.of(frankfurt), CATALOG.locationOf(CloudProvider.GCP, "europe-west3"));
        assertEquals(CATALOG.locationOf(CloudProvider.AZURE, "westeurope"),
                CATALOG.locationOf(CloudProvider.GCP, "europe-west4"), "Amsterdam and Eemshaven");
    }

    @Test
    void unknownCodes_haveNoLocation() {
        assertEquals(Optional.empty(), CATALOG.locationOf(CloudProvider.AWS, "global"));
        assertEquals(Optional.empty(), CATALOG.locationOf(CloudProvider.AWS, "xx-nowhere-1"));
        assertEquals(Optional.empty(), CATALOG.locationOf(CloudProvider.GCP, "eu-central-1"),
                "Another provider's code");
    }

    @Test
    void demoRegions_areInTheCatalog() {
        List<Region> regions = new DemoDataService().getDashboard("2026-01").summary().regions().regions();

        assertTrue(regions.size() > 10, "The demo should have regions at all");
        for (Region region : regions) {
            assertTrue(region.isGlobal() || CATALOG.locationOf(region.provider(), region.code()).isPresent(),
                    region.provider() + " " + region.code());
        }
    }

    /** The points of a path of absolute moves and relative lines, the commands the base map uses. */
    private static List<Point> vertices(String path) {
        List<Point> vertices = new ArrayList<>();
        Matcher tokens = Pattern.compile("[A-Za-z]|-?[\\d.]+").matcher(path);
        char command = 0;
        double x = 0;
        double y = 0;
        Point start = new Point(0, 0);
        while (tokens.find()) {
            String token = tokens.group();
            if (Character.isLetter(token.charAt(0))) {
                command = token.charAt(0);
                if (command == 'z' || command == 'Z') {
                    x = start.x();
                    y = start.y();
                }
                continue;
            }
            double a = Double.parseDouble(token);
            assertTrue(tokens.find(), "A coordinate without its pair");
            double b = Double.parseDouble(tokens.group());
            switch (command) {
                case 'M' -> {
                    x = a;
                    y = b;
                    start = new Point(x, y);
                    command = 'L';
                }
                case 'L' -> {
                    x = a;
                    y = b;
                }
                case 'l' -> {
                    x += a;
                    y += b;
                }
                default -> fail("The test doesn't read the command " + command);
            }
            vertices.add(new Point(x, y));
        }
        return vertices;
    }
}
