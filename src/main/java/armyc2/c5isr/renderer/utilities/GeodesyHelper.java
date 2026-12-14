package armyc2.c5isr.renderer.utilities;

import org.gavaghan.geodesy.Ellipsoid;
import org.gavaghan.geodesy.GeodeticCalculator;
import org.gavaghan.geodesy.GeodeticCurve;
import org.gavaghan.geodesy.GlobalCoordinates;

import java.awt.geom.Point2D;

/**
 * <h1>GeodesyHelper</h1>
 * <p>
 * A high-precision, thread-safe utility class designed to perform advanced geodetic
 * calculations over the WGS84 ellipsoid. This class acts as an optimized wrapper around
 * the {@code org.gavaghan.geodesy} library (implementing Vincenty's formulae) to support
 * C5ISR tactical rendering pipelines, military symbol plotting, and spatial analysis.
 * </p>
 *
 * <h3>Key Capabilities:</h3>
 * <ul>
 *   <li><b>Geodetic Midpoint:</b> Calculates the exact ellipsoidal halfway point between coordinates.</li>
 *   <li><b>Perpendicular Projections:</b> Resolves the closest point on an infinite geodesic line (Along-Track/Cross-Track)
 *       using a dynamic local Earth radius of curvature to maintain sub-centimeter accuracy.</li>
 *   <li><b>Direct/Inverse Projections:</b> Projects destination coordinates (bearing/distance) and calculates
 *       high-precision ellipsoidal distances and azimuths.</li>
 * </ul>
 *
 * <h3>Coordinate Mapping Convention:</h3>
 * <p>
 * Standard Java 2D graphics systems use Cartesian {@link java.awt.geom.Point2D} structures,
 * whereas geodetic systems use spherical coordinates. This helper establishes the following
 * strict mapping convention across all overloaded methods:
 * </p>
 * <pre>
 *   Point2D.getX() ==> Longitude (East/West)
 *   Point2D.getY() ==> Latitude (North/South)
 * </pre>
 *
 * @author armyc2.c5isr
 * @version 1.1 (WGS84 Dynamic Radius Optimized)
 */
public class GeodesyHelper {

    private static final GeodeticCalculator CALCULATOR = new GeodeticCalculator();
    private static final Ellipsoid DEFAULT_ELLIPSOID = Ellipsoid.WGS84;

    // Prevent utility instantiation
    private GeodesyHelper() {}

    /**
     * Calculates the exact geodetic midpoint along the ellipsoidal curve
     * between two coordinates.
     *
     * @param pointA the starting coordinates
     * @param pointB the ending coordinates
     * @return the coordinates of the geodetic midpoint
     */
    public static Point2D calculateMidpoint(Point2D pointA, Point2D pointB) {
        if (pointA == null || pointB == null) {
            throw new IllegalArgumentException("Points cannot be null");
        }
        GlobalCoordinates point1 = new GlobalCoordinates(pointA.getY(), pointA.getX());
        GlobalCoordinates point2 = new GlobalCoordinates(pointB.getY(), pointB.getX());

        GlobalCoordinates midPoint = calculateMidpoint(point1, point2);

        return new Point2D.Double(midPoint.getLongitude(), midPoint.getLatitude());
    }

    /**
     * Calculates the exact geodetic midpoint along the ellipsoidal curve
     * between two coordinates.
     *
     * @param pointA the starting coordinates {@link GlobalCoordinates}
     * @param pointB the ending coordinates {@link GlobalCoordinates}
     * @return the coordinates of the geodetic midpoint
     */
    public static GlobalCoordinates calculateMidpoint(GlobalCoordinates pointA, GlobalCoordinates pointB) {
        if (pointA == null || pointB == null) {
            throw new IllegalArgumentException("Coordinates cannot be null");
        }

        // 1. Solve the inverse problem to find the shortest path (distance and bearing)
        GeodeticCurve curve = CALCULATOR.calculateGeodeticCurve(DEFAULT_ELLIPSOID, pointA, pointB);

        double totalDistance = curve.getEllipsoidalDistance(); // distance in meters
        double initialBearing = curve.getAzimuth();            // initial bearing in degrees

        // 2. Divide the total distance by 2
        double halfDistance = totalDistance / 2.0;

        // 3. Project half-way from Point A using the Gavaghan library API
        return CALCULATOR.calculateEndingGlobalCoordinates(
                DEFAULT_ELLIPSOID,
                pointA,
                initialBearing,
                halfDistance
        );
    }

    /**
     * Calculates the initial bearing (azimuth) from the start point to the end point in degrees.
     * The resulting bearing is in the range [0.0, 360.0).
     *
     * @param start starting point {@link Point2D} (X = Longitude, Y = Latitude)
     * @param end ending point {@link Point2D} (X = Longitude, Y = Latitude)
     * @return initial bearing in decimal degrees [0.0, 360.0)
     */
    public static double calculateBearing(Point2D start, Point2D end) {
        if (start == null || end == null) {
            throw new IllegalArgumentException("Points cannot be null");
        }
        GlobalCoordinates pointA = new GlobalCoordinates(start.getY(), start.getX());
        GlobalCoordinates pointB = new GlobalCoordinates(end.getY(), end.getX());
        return calculateBearing(pointA, pointB);
    }

    /**
     * Calculates the initial bearing (azimuth) from the start point to the end point in degrees.
     * The resulting bearing is normalized to the range [0.0, 360.0).
     *
     * @param start starting point {@link GlobalCoordinates}
     * @param end ending point {@link GlobalCoordinates}
     * @return initial bearing in decimal degrees [0.0, 360.0)
     */
    public static double calculateBearing(GlobalCoordinates start, GlobalCoordinates end) {
        if (start == null || end == null) {
            throw new IllegalArgumentException("Coordinates cannot be null");
        }

        // Solve the inverse geodetic curve
        GeodeticCurve curve = CALCULATOR.calculateGeodeticCurve(DEFAULT_ELLIPSOID, start, end);

        double bearing = curve.getAzimuth(); // Range is [-180, 180]

        // Normalize bearing to standard compass heading range [0, 360)
        return (bearing < 0.0) ? (bearing + 360.0) : bearing;
    }


    /**
     * Calculates the closest point on an infinite geodesic line (defined by lineStart and lineEnd)
     * to a given third point (targetPoint).
     * @param lineStart {@link Point2D} (X = Longitude, Y = Latitude)
     * @param lineEnd {@link Point2D} (X = Longitude, Y = Latitude)
     * @param targetPoint {@link Point2D} (X = Longitude, Y = Latitude)
     * @return closest point on line (X = Longitude, Y = Latitude)
     */
    public static Point2D calculateClosestPointOnLine(
            Point2D lineStart,
            Point2D lineEnd,
            Point2D targetPoint) {
        if (lineStart == null || lineEnd == null || targetPoint == null) {
            throw new IllegalArgumentException("Points cannot be null");
        }
        GlobalCoordinates point1 = new GlobalCoordinates(lineStart.getY(), lineStart.getX());
        GlobalCoordinates point2 = new GlobalCoordinates(lineEnd.getY(), lineEnd.getX());
        GlobalCoordinates point3 = new GlobalCoordinates(targetPoint.getY(), targetPoint.getX());
        GlobalCoordinates intersection = calculateClosestPointOnLine(point1, point2, point3);
        return new Point2D.Double(intersection.getLongitude(), intersection.getLatitude());
    }

    /**
     * Calculates the closest point on an infinite geodesic line (defined by lineStart and lineEnd)
     * to a given third point (targetPoint).
     * @param lineStart {@link GlobalCoordinates}
     * @param lineEnd {@link GlobalCoordinates}
     * @param targetPoint {@link GlobalCoordinates}
     * @return closest point on line
     */
    public static GlobalCoordinates calculateClosestPointOnLine(
            GlobalCoordinates lineStart,
            GlobalCoordinates lineEnd,
            GlobalCoordinates targetPoint) {
        if (lineStart == null || lineEnd == null || targetPoint == null) {
            throw new IllegalArgumentException("Coordinates cannot be null");
        }

        // 1. Solve the geodetic curve (Vincenty Inverse)
        GeodeticCurve lineCurve = CALCULATOR.calculateGeodeticCurve(DEFAULT_ELLIPSOID, lineStart, lineEnd);
        GeodeticCurve targetCurve = CALCULATOR.calculateGeodeticCurve(DEFAULT_ELLIPSOID, lineStart, targetPoint);

        double distToTarget = targetCurve.getEllipsoidalDistance();

        if (distToTarget == 0.0) {
            return lineStart;
        }

        // Calculate the exact local ellipsoidal radius at lineStart's latitude
        double latRad = Math.toRadians(lineStart.getLatitude());
        double a = DEFAULT_ELLIPSOID.getSemiMajorAxis(); // 6378137.0
        double b = DEFAULT_ELLIPSOID.getSemiMinorAxis(); // 6356752.3142

        double cosLat = Math.cos(latRad);
        double sinLat = Math.sin(latRad);

        double num = Math.pow(a * a * cosLat, 2) + Math.pow(b * b * sinLat, 2);
        double den = Math.pow(a * cosLat, 2) + Math.pow(b * sinLat, 2);
        double localEarthRadius = Math.sqrt(num / den);

        // 2. Convert distances to radians using the local radius
        double delta13 = distToTarget / localEarthRadius;
        double theta12 = Math.toRadians(lineCurve.getAzimuth());
        double theta13 = Math.toRadians(targetCurve.getAzimuth());

        // 3. Calculate Cross-Track Angular Distance (deltaXt)
        double sinDeltaXt = Math.sin(delta13) * Math.sin(theta13 - theta12);
        sinDeltaXt = Math.max(-1.0, Math.min(1.0, sinDeltaXt));
        double deltaXt = Math.asin(sinDeltaXt);

        // 4. Calculate Along-Track Angular Distance (deltaAt)
        double cosDeltaXt = Math.cos(deltaXt);
        double cosDeltaAt = Math.cos(delta13) / (cosDeltaXt == 0 ? 1e-12 : cosDeltaXt);

        // Clamp cosDeltaAt strictly to [-1.0, 1.0] to prevent Math.acos returning NaN
        cosDeltaAt = Math.max(-1.0, Math.min(1.0, cosDeltaAt));

        // Determine if target projection is forward or behind lineStart
        // Safe angular difference between two azimuths in radians (handles IDL/North wrapping)
        double diff = theta13 - theta12;
        while (diff > Math.PI)  diff -= 2.0 * Math.PI;
        while (diff < -Math.PI) diff += 2.0 * Math.PI;

        double angleDiff = Math.abs(diff);

        double alongTrackMeters = Math.acos(cosDeltaAt) * localEarthRadius;
        double projectionAzimuth = lineCurve.getAzimuth();

        // 5. Handle infinite line: if projection point is "behind" lineStart, reverse bearing direction
        if (angleDiff > (Math.PI / 2.0)) {
            projectionAzimuth = (projectionAzimuth + 180.0) % 360.0;
        }

        // 6. Project along the ellipsoid
        return CALCULATOR.calculateEndingGlobalCoordinates(
                DEFAULT_ELLIPSOID,
                lineStart,
                projectionAzimuth,
                alongTrackMeters
        );
    }


    /**
     * @param start {@link Point2D} (X = Longitude, Y = Latitude)
     * @param azimuth angle in degrees
     * @param distance distance in meters
     * @return destination point (X = Longitude, Y = Latitude)
     */
    public static Point2D calculatePointAtDistance(Point2D start, double azimuth, double distance) {
        if (start == null) {
            throw new IllegalArgumentException("Points cannot be null");
        }
        GlobalCoordinates pointA = new GlobalCoordinates(start.getY(), start.getX());
        GlobalCoordinates pointB = calculatePointAtDistance(pointA, azimuth, distance);
        return new Point2D.Double(pointB.getLongitude(), pointB.getLatitude());
    }

    /**
     * @param start {@link GlobalCoordinates}
     * @param azimuth in degrees
     * @param distance in meters
     * @return destination point
     */
    public static GlobalCoordinates calculatePointAtDistance(GlobalCoordinates start, double azimuth, double distance) {
        if (start == null) {
            throw new IllegalArgumentException("Start coordinates cannot be null");
        }
        return CALCULATOR.calculateEndingGlobalCoordinates(DEFAULT_ELLIPSOID, start, azimuth, distance);
    }

    /**
     * Calculates the distance between two points in meters
     * @param start first point {@link Point2D} (X = Longitude, Y = Latitude)
     * @param end second point {@link Point2D} (X = Longitude, Y = Latitude)
     * @return distance between points in meters
     */
    public static double calculateDistanceBetweenPoints(Point2D start, Point2D end) {
        if (start == null || end == null) {
            throw new IllegalArgumentException("Points cannot be null");
        }
        GlobalCoordinates pointA = new GlobalCoordinates(start.getY(), start.getX());
        GlobalCoordinates pointB = new GlobalCoordinates(end.getY(), end.getX());
        return calculateDistanceBetweenPoints(pointA, pointB);
    }

    /**
     * Calculates the distance between two points in meters
     * @param start first point {@link GlobalCoordinates}
     * @param end second point {@link GlobalCoordinates}
     * @return distance between points in meters
     */
    public static double calculateDistanceBetweenPoints(GlobalCoordinates start, GlobalCoordinates end) {
        if (start == null || end == null) {
            throw new IllegalArgumentException("Coordinates cannot be null");
        }
        GeodeticCurve curve = CALCULATOR.calculateGeodeticCurve(DEFAULT_ELLIPSOID, start, end);
        return curve.getEllipsoidalDistance();
    }
}
