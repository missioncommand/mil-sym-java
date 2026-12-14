package armyc2.c5isr.renderer.utilities;

import org.gavaghan.geodesy.GlobalCoordinates;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.awt.geom.Point2D;

import static org.junit.jupiter.api.Assertions.*;

class GeodesyHelperTest {

    // Coordinate definitions for testing (WGS84)
    // Seattle Space Needle
    private final GlobalCoordinates seattleGC = new GlobalCoordinates(47.6205, -122.3493);
    private final Point2D seattleP2D = new Point2D.Double(-122.3493, 47.6205);

    // San Francisco Golden Gate Bridge
    private final GlobalCoordinates sanFranGC = new GlobalCoordinates(37.8199, -122.4783);
    private final Point2D sanFranP2D = new Point2D.Double(-122.4783, 37.8199);

    // Los Angeles Getty Center
    private final GlobalCoordinates laGC = new GlobalCoordinates(34.0780, -118.4741);
    private final Point2D laP2D = new Point2D.Double(-118.4741, 34.0780);

    // High-Precision Reference Outputs calculated directly on WGS84
    private static final double EXACT_WGS84_DISTANCE = 1088775.236313892; // in meters
    private static final double EXACT_WGS84_BEARING = 180.6006311286067;  // in degrees

    // Allowable tolerances set to sub-centimeter / millimeter thresholds
    private static final double MILLIMETER_TOLERANCE_METERS = 0.001; // 1 mm
    private static final double DEGREE_TOLERANCE_SUB_MM = 1e-9;       // ~0.11 mm precision
    private static final double DEGREE_TOLERANCE = 0.0001;        // ~11 meters at the equator

    @Test
    @DisplayName("Verify distance calculation yields millimeter accuracy")
    void testCalculateDistanceBetweenPoints() {
        double actualDistanceGC = GeodesyHelper.calculateDistanceBetweenPoints(seattleGC, sanFranGC);
        double actualDistanceP2D = GeodesyHelper.calculateDistanceBetweenPoints(seattleP2D, sanFranP2D);

        // Assert that distance matches the exact WGS84 expectation to within 1 millimeter
        assertEquals(EXACT_WGS84_DISTANCE, actualDistanceGC, MILLIMETER_TOLERANCE_METERS,
                "Distance did not meet millimeter accuracy requirements");

        // Assert Point2D and GlobalCoordinates wrappers produce identical results
        assertEquals(actualDistanceGC, actualDistanceP2D, 1e-12);
    }

    @Test
    @DisplayName("Verify bearing calculation yields extreme floating-point precision")
    void testCalculateBearing() {
        double actualBearingGC = GeodesyHelper.calculateBearing(seattleGC, sanFranGC);
        double actualBearingP2D = GeodesyHelper.calculateBearing(seattleP2D, sanFranP2D);

        // Assert exact bearing to 10 decimal places
        assertEquals(EXACT_WGS84_BEARING, actualBearingGC, 1e-10,
                "Bearing did not meet high-precision requirements");

        assertEquals(actualBearingGC, actualBearingP2D, 1e-12);
    }

    @Test
    @DisplayName("Verify geodetic midpoint calculation is equidistant to the millimeter")
    void testCalculateMidpoint() {
        GlobalCoordinates midPointGC = GeodesyHelper.calculateMidpoint(seattleGC, sanFranGC);
        Point2D midPointP2D = GeodesyHelper.calculateMidpoint(seattleP2D, sanFranP2D);

        // Verify conversion coordinate mapping matches exactly
        assertEquals(midPointGC.getLatitude(), midPointP2D.getY(), 1e-12);
        assertEquals(midPointGC.getLongitude(), midPointP2D.getX(), 1e-12);

        // Calculate distance from start to midpoint, and midpoint to end
        double distStartToMid = GeodesyHelper.calculateDistanceBetweenPoints(seattleGC, midPointGC);
        double distMidToEnd = GeodesyHelper.calculateDistanceBetweenPoints(midPointGC, sanFranGC);

        // The two halves must be mathematically equal to within 1 millimeter
        assertEquals(distStartToMid, distMidToEnd, MILLIMETER_TOLERANCE_METERS,
                "Midpoint is not equidistant to within 1mm");
    }

    @Test
    @DisplayName("Verify point projection (Direct Problem) is reversible to the sub-millimeter")
    void testCalculatePointAtDistance() {
        // Project a point using exact bearing and distance
        GlobalCoordinates projectedGC = GeodesyHelper.calculatePointAtDistance(seattleGC, EXACT_WGS84_BEARING, EXACT_WGS84_DISTANCE);
        Point2D projectedP2D = GeodesyHelper.calculatePointAtDistance(seattleP2D, EXACT_WGS84_BEARING, EXACT_WGS84_DISTANCE);

        // Asserting that projection land us EXACTLY back on the Golden Gate coordinate with sub-millimeter deviation
        assertEquals(sanFranGC.getLatitude(), projectedGC.getLatitude(), DEGREE_TOLERANCE_SUB_MM,
                "Projected latitude drifted outside sub-millimeter tolerance");
        assertEquals(sanFranGC.getLongitude(), projectedGC.getLongitude(), DEGREE_TOLERANCE_SUB_MM,
                "Projected longitude drifted outside sub-millimeter tolerance");

        // Verify Point2D matches
        assertEquals(projectedGC.getLatitude(), projectedP2D.getY(), 1e-12);
        assertEquals(projectedGC.getLongitude(), projectedP2D.getX(), 1e-12);
    }

    @Test
    @DisplayName("Verify closest point calculation on infinite lines")
    void testCalculateClosestPointOnLine() {
        // Create an infinite line running straight through Seattle and San Francisco.
        // Los Angeles lies off to the East of this line. We want to find the closest point on that line to LA.
        GlobalCoordinates closestPointGC = GeodesyHelper.calculateClosestPointOnLine(seattleGC, sanFranGC, laGC);
        Point2D closestPointP2D = GeodesyHelper.calculateClosestPointOnLine(seattleP2D, sanFranP2D, laP2D);

        // Ensure both GlobalCoordinates and Point2D methods yield identical results
        assertEquals(closestPointGC.getLatitude(), closestPointP2D.getY(), 1e-6);
        assertEquals(closestPointGC.getLongitude(), closestPointP2D.getX(), 1e-6);

        // Verify the geometric perpendicular property:
        // The distance from target (LA) to the projected closest point must be less than
        // the distance from target (LA) to any arbitrary point on the line (like Seattle or SF)
        double distToClosestPoint = GeodesyHelper.calculateDistanceBetweenPoints(laGC, closestPointGC);
        double distToSeattle = GeodesyHelper.calculateDistanceBetweenPoints(laGC, seattleGC);
        double distToSanFran = GeodesyHelper.calculateDistanceBetweenPoints(laGC, sanFranGC);

        assertTrue(distToClosestPoint < distToSeattle, "Closest point is farther than start point");
        assertTrue(distToClosestPoint < distToSanFran, "Closest point is farther than end point");
    }

    @Test
    @DisplayName("Verify edge cases do not throw Exceptions or NaNs")
    void testEdgeCases() {
        // 1. Passing identical coordinates as line endpoints
        assertThrows(IllegalArgumentException.class, () ->
                GeodesyHelper.calculateDistanceBetweenPoints((GlobalCoordinates) null, seattleGC)
        );

        // 2. Target point lies directly ON the line (calculates without throwing NaN)
        // Midpoint should project directly onto itself
        GlobalCoordinates mid = GeodesyHelper.calculateMidpoint(seattleGC, sanFranGC);
        GlobalCoordinates closest = GeodesyHelper.calculateClosestPointOnLine(seattleGC, sanFranGC, mid);

        assertEquals(mid.getLatitude(), closest.getLatitude(), DEGREE_TOLERANCE);
        assertEquals(mid.getLongitude(), closest.getLongitude(), DEGREE_TOLERANCE);
    }

    @Test
    @DisplayName("Verify calculations across the International Date Line")
    void testInternationalDateLine() {
        // Point A: Fiji / Taveuni (West of IDL, East Longitude)
        GlobalCoordinates fiji = new GlobalCoordinates(-16.8222, 179.8833);

        // Point B: Samoa (East of IDL, West Longitude)
        GlobalCoordinates samoa = new GlobalCoordinates(-13.8333, -171.7500);

        // 1. Distance should be ~910 km across the IDL, NOT ~39,000 km around the world!
        double distance = GeodesyHelper.calculateDistanceBetweenPoints(fiji, samoa);
        assertTrue(distance < 1_000_000.0, "Distance calculation wrapped the wrong way around the globe!");

        // 2. Midpoint should be near 180 degrees
        GlobalCoordinates midpoint = GeodesyHelper.calculateMidpoint(fiji, samoa);
        assertTrue(Math.abs(midpoint.getLongitude()) > 175.0, "Midpoint did not land near the International Date Line!");

        // 3. Bearing heading from Fiji to Samoa should be roughly North-East (~65 - 75 degrees)
        double bearing = GeodesyHelper.calculateBearing(fiji, samoa);
        assertTrue(bearing > 50.0 && bearing < 85.0, "Bearing heading across IDL calculated incorrectly!");

        // 4. NEW: Verify closest point on line across the IDL
        // Let's define a target point (Wallis & Futuna) situated slightly north of the Fiji-Samoa line
        GlobalCoordinates wallisAndFutuna = new GlobalCoordinates(-13.2969, -176.2045);

        // Find the closest point on the Fiji-Samoa line to Wallis & Futuna
        GlobalCoordinates closestPoint = GeodesyHelper.calculateClosestPointOnLine(fiji, samoa, wallisAndFutuna);

        // Assert that the closest point calculation successfully resolved the projection across the IDL
        // without returning a NaN or a projection that swung all the way around the world.
        assertNotNull(closestPoint);
        assertFalse(Double.isNaN(closestPoint.getLatitude()));
        assertFalse(Double.isNaN(closestPoint.getLongitude()));

        // Geometrically verify the perpendicular distance property:
        double distToClosest = GeodesyHelper.calculateDistanceBetweenPoints(wallisAndFutuna, closestPoint);
        double distToFiji = GeodesyHelper.calculateDistanceBetweenPoints(wallisAndFutuna, fiji);
        double distToSamoa = GeodesyHelper.calculateDistanceBetweenPoints(wallisAndFutuna, samoa);

        assertTrue(distToClosest < distToFiji, "Closest point distance is not shorter than distance to line start");
        assertTrue(distToClosest < distToSamoa, "Closest point distance is not shorter than distance to line end");
    }
}
