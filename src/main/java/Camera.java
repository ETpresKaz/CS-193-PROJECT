/**
 * Camera class
 * Converts distances to pixels and also sizes.
 * The camera has a center point in world space and a zoom level,
 * so it can follow a body and zoom in or out.
 * @author Ethan Kazenske
 * @version 1.1
 * @since 2026-11-27
 */

public class Camera {
    // low enough to fit Neptune's orbit on screen from the default Earth view
    public static final double MIN_ZOOM = 1e-6;
    public static final double MAX_ZOOM = 1000.0;
    private final double baseScale;
    private final double viewportWidth;
    private final double viewportHeight;
    private double zoom;
    private Vector2D center;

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
        this.center = new Vector2D(0, 0);
    }

    public double worldToScreenX(double worldX) {
        return this.viewportWidth / 2.0 + (worldX - this.center.getX()) * getScale();
    }

    public double worldToScreenY(double worldY) {
        return this.viewportHeight / 2.0 - (worldY - this.center.getY()) * getScale();
    }

    /**
     * @return whether a world point is inside the view, with a margin in pixels
     */
    public boolean isOnScreen(Vector2D world, double marginPixels) {
        double x = worldToScreenX(world.getX());
        double y = worldToScreenY(world.getY());
        return x >= -marginPixels && x <= viewportWidth + marginPixels
                && y >= -marginPixels && y <= viewportHeight + marginPixels;
    }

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

    public Vector2D getCenter() {
        return this.center;
    }

    public void setCenter(Vector2D center) {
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
