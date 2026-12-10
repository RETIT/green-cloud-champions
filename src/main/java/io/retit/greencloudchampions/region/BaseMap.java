package io.retit.greencloudchampions.region;

/**
 * The world map that the locations are drawn on, an equirectangular projection: one
 * degree is {@code pixelsPerDegree} in both directions.
 *
 * @param viewBox of the SVG, without Antarctica
 * @param west    the longitude at x = 0
 * @param north   the latitude at y = 0
 * @param land    the SVG path of the land
 */
public record BaseMap(String viewBox, double west, double north, double pixelsPerDegree, String land) {

    public record Point(double x, double y) {}

    public double width() {
        return Double.parseDouble(viewBox.trim().split("\\s+")[2]);
    }

    public Point project(double lat, double lon) {
        return new Point((lon - west) * pixelsPerDegree, (north - lat) * pixelsPerDegree);
    }
}
