/**
 * Camera class
 * Turns world positions (meters, 3D) into screen pixels.
 *
 * The camera looks at a center point (the focus, which it follows) from a
 * direction set by two angles, and can orbit round it:
 *
 *   elevation  how high above the ecliptic (the xy plane) it looks from:
 *              90 degrees straight down from the north, 0 edge-on, -90 from the south
 *   azimuth    how far it has swung round the z axis
 *
 * The view is orthographic (no perspective): a point is moved by the center,
 * then split along the screen's right and up directions,
 *
 *   tilt t = 90 - elevation, about x:   up = y cos t + z sin t,   toward viewer = z cos t - y sin t,   right = x
 *   then all three turned by the azimuth about z
 *   screen x = width / 2  + (p - c) . right * scale
 *   screen y = height / 2 - (p - c) . up * scale
 *   depth    = (p - c) . toward viewer   (larger is nearer)
 *
 * so sizes and the zoom mean the same at every angle, from a low orbit out to
 * Neptune. Straight down with no azimuth is the plain top view: x to the right, y up.
 * @author Ethan Kazenske
 * @version 2.0
 * @since 2026-11-27
 */

public class Camera {
    // low enough to fit Neptune's orbit on screen from the default Earth view
    public static final double MIN_ZOOM = 1e-6;
    public static final double MAX_ZOOM = 1000.0;
    public static final double TOP_DOWN = Math.PI / 2;
    private final double baseScale;
    private final double viewportWidth;
    private final double viewportHeight;
    private double zoom;
    private Vector3D center;
    private double azimuth = 0;
    private double elevation = TOP_DOWN;
    // screen directions in world space, kept in step with the two angles
    private Vector3D right;
    private Vector3D up;
    private Vector3D towardViewer;

    public Camera(double scale, double viewportWidth, double viewportHeight) {
        if (scale <= 0) {
            throw new IllegalArgumentException("Scale must be positive");
        }
        if (viewportWidth <= 0 || viewportHeight <= 0) {
            throw new IllegalArgumentException("Viewport size must be positive");
        }
        this.baseScale = scale;
        this.viewportWidth = viewportWidth;
        this.viewportHeight = viewportHeight;
        this.zoom = 1.0;
        this.center = Vector3D.ZERO;
        updateAxes();
    }

    // ---------- projection ----------

    public double worldToScreenX(Vector3D world) {
        return this.viewportWidth / 2.0 + world.subtract(center).dot(right) * getScale();
    }

    public double worldToScreenY(Vector3D world) {
        return this.viewportHeight / 2.0 - world.subtract(center).dot(up) * getScale();
    }

    /**
     * @return how far a point is toward the viewer from the center, in meters: larger is nearer
     */
    public double depth(Vector3D world) {
        return world.subtract(center).dot(towardViewer);
    }

    /**
     * @return whether a world point is inside the view, with a margin in pixels
     */
    public boolean isOnScreen(Vector3D world, double marginPixels) {
        double x = worldToScreenX(world);
        double y = worldToScreenY(world);
        return x >= -marginPixels && x <= viewportWidth + marginPixels
                && y >= -marginPixels && y <= viewportHeight + marginPixels;
    }

    /**
     * @return the screen direction (pixels right, pixels down) a world direction points along, not normalized
     */
    public double[] screenDirection(Vector3D worldDirection) {
        return new double[] {worldDirection.dot(right), -worldDirection.dot(up)};
    }

    // ---------- rotation ----------

    /**
     * @return radians the camera has swung round the z axis
     */
    public double getAzimuth() {
        return azimuth;
    }

    /**
     * @return radians above the ecliptic the camera looks from: pi/2 straight down, 0 edge-on, -pi/2 from below
     */
    public double getElevation() {
        return elevation;
    }

    /**
     * Sets the viewing direction. The azimuth wraps round; the elevation stops at straight up and straight down.
     */
    public void setRotation(double azimuth, double elevation) {
        if (Double.isNaN(azimuth) || Double.isNaN(elevation)) {
            throw new IllegalArgumentException("Angles must be numbers");
        }
        this.azimuth = Math.IEEEremainder(azimuth, 2 * Math.PI);
        this.elevation = Math.max(-TOP_DOWN, Math.min(TOP_DOWN, elevation));
        updateAxes();
    }

    /**
     * Orbits the camera round its center.
     */
    public void rotateBy(double deltaAzimuth, double deltaElevation) {
        setRotation(azimuth + deltaAzimuth, elevation + deltaElevation);
    }

    /**
     * Back to looking straight down from the north, x to the right.
     */
    public void resetRotation() {
        setRotation(0, TOP_DOWN);
    }

    private void updateAxes() {
        double tilt = TOP_DOWN - elevation;
        Vector3D tiltedUp = new Vector3D(0, Math.cos(tilt), Math.sin(tilt));
        Vector3D tiltedToward = new Vector3D(0, -Math.sin(tilt), Math.cos(tilt));
        right = Vector3D.UNIT_X.rotateAboutZ(azimuth);
        up = tiltedUp.rotateAboutZ(azimuth);
        towardViewer = tiltedToward.rotateAboutZ(azimuth);
    }

    // ---------- zoom and center ----------

    public double getScale() {
        return this.baseScale * this.zoom;
    }

    public double getZoom() {
        return this.zoom;
    }

    public void setZoom(double zoom) {
        if (zoom <= 0 || Double.isNaN(zoom)) {
            throw new IllegalArgumentException("Zoom must be positive");
        }
        this.zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
    }

    public void zoomBy(double factor) {
        if (factor <= 0 || Double.isNaN(factor)) {
            throw new IllegalArgumentException("Zoom factor must be positive");
        }
        setZoom(this.zoom * factor);
    }

    /**
     * Zooms so a circle of this radius around the center just fits the shorter side of the view.
     * @param meters radius to fit, in world meters
     */
    public void setViewRadius(double meters) {
        if (meters <= 0 || Double.isNaN(meters)) {
            throw new IllegalArgumentException("View radius must be positive");
        }
        double halfView = Math.min(viewportWidth, viewportHeight) / 2.0;
        setZoom(halfView / (meters * baseScale));
    }

    public void resetZoom() {
        this.zoom = 1.0;
    }

    public Vector3D getCenter() {
        return this.center;
    }

    public void setCenter(Vector3D center) {
        if (center == null) {
            throw new IllegalArgumentException("Center cannot be null");
        }
        this.center = center;
    }

    public double getViewportWidth() {
        return this.viewportWidth;
    }

    public double getViewportHeight() {
        return this.viewportHeight;
    }
}
