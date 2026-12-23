import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Renderer class
 * Uses Camera with canvas to draw the sim. Bodies are drawn farthest first,
 * so a nearer one covers what is behind it whichever way the camera looks.
 * A small x/y/z marker in the corner shows which way the camera is turned.
 * @author Ethan Kazenske
 * @version 2.0
 * @since 2026-11-27
 */
public class Renderer {
    private static final double DEFAULT_VIEW_RADII = 4.0;
    private static final double SHIP_SIZE = 10.0;
    // bodies never shrink below this on screen, so far-away planets stay visible
    private static final double MIN_BODY_PIXELS = 1.5;
    private static final Color BACKGROUND_COLOR = Color.BLACK;
    private static final Color PLANET_COLOR = Color.DODGERBLUE;
    private static final Color MOON_COLOR = Color.LIGHTGRAY;
    private static final Color SHIP_COLOR = Color.WHITE;
    private static final Color OTHER_SHIP_COLOR = Color.rgb(120, 200, 255);
    private static final Color WRECK_COLOR = Color.ORANGERED;
    private static final Color SHIP_TRAIL_COLOR = Color.rgb(255, 255, 255, 0.45);
    private static final Color OTHER_SHIP_TRAIL_COLOR = Color.rgb(120, 200, 255, 0.3);
    private static final Color PREDICTION_COLOR = Color.rgb(255, 170, 60, 0.85);
    private static final Color BODY_TRAIL_COLOR = Color.rgb(200, 200, 200, 0.3);
    private static final double AXES_LENGTH = 26.0;
    private static final double AXES_MARGIN = 46.0;
    private static final Color[] AXIS_COLORS = {Color.rgb(235, 90, 90), Color.rgb(110, 210, 110), Color.rgb(100, 150, 255)};
    private static final String[] AXIS_NAMES = {"x", "y", "z"};
    private static final Vector3D[] AXES = {Vector3D.UNIT_X, Vector3D.UNIT_Y, Vector3D.UNIT_Z};
    private final Canvas canvas;
    private final GraphicsContext gc;
    private final Camera camera;

    public Renderer(Canvas canvas) {
        if (canvas == null) {
            throw new IllegalArgumentException("Canvas cannot be null");
        }
        this.canvas = canvas;
        this.gc = canvas.getGraphicsContext2D();
        double halfView = Math.min(canvas.getWidth(), canvas.getHeight()) / 2.0;
        double scale = halfView / (DEFAULT_VIEW_RADII * Constants.EARTH_RADIUS);
        this.camera = new Camera(scale, canvas.getWidth(), canvas.getHeight());
    }

    public Renderer(Canvas canvas, Camera camera) {
        if (canvas == null) {
            throw new IllegalArgumentException("Canvas cannot be null");
        }
        if (camera == null) {
            throw new IllegalArgumentException("Camera cannot be null");
        }
        this.canvas = canvas;
        this.gc = canvas.getGraphicsContext2D();
        this.camera = camera;
    }

    /**
     * Draws every body and every ship, with no prediction.
     */
    public void render(Simulation simulation) {
        if (simulation == null) {
            throw new IllegalArgumentException("Simulation cannot be null");
        }
        render(simulation, null, simulation.getShip(), simulation.getShips());
    }

    /**
     * @param prediction predicted coasting path to draw dashed, or null for none
     * @param selectedShip the focused ship, drawn brighter than the others, or null
     * @param visibleShips the ships to draw (with their trails); the rest are hidden
     */
    public void render(Simulation simulation, TrajectoryPredictor.Prediction prediction, Spacecraft selectedShip,
            List<Spacecraft> visibleShips) {
        if (simulation == null || visibleShips == null) {
            throw new IllegalArgumentException("Simulation and visible ships cannot be null");
        }
        clear();
        drawTrails(simulation, selectedShip, visibleShips);
        if (prediction != null) {
            drawPrediction(prediction);
        }
        // each body's color comes from the world file; without one, the top body is
        // drawn as a planet and everything orbiting it as a moon. Farthest first, so nearer ones cover them
        List<CelestialBody> bodies = new ArrayList<>(simulation.getCelestialBodies());
        bodies.sort(Comparator.comparingDouble(body -> camera.depth(body.getPosition())));
        for (CelestialBody body : bodies) {
            Color fallback = simulation.getParent(body) == null ? PLANET_COLOR : MOON_COLOR;
            drawBody(body, body.getColor() == null ? fallback : Color.web(body.getColor()));
        }
        for (Spacecraft ship : visibleShips) {
            if (ship != selectedShip) {
                drawShip(simulation, ship, OTHER_SHIP_COLOR);
            }
        }
        if (selectedShip != null && visibleShips.contains(selectedShip)) {
            // selected ship last, so it is on top
            drawShip(simulation, selectedShip, SHIP_COLOR);
        }
        drawAxes();
    }

    /**
     * The x, y and z directions as the camera sees them, in the bottom right corner.
     * An axis pointing away from the viewer is drawn faint.
     */
    private void drawAxes() {
        double originX = canvas.getWidth() - AXES_MARGIN;
        double originY = canvas.getHeight() - AXES_MARGIN;
        gc.setFont(Font.font("Monospaced", 11));
        gc.setLineWidth(1.5);
        for (int i = 0; i < AXES.length; i++) {
            double[] d = camera.screenDirection(AXES[i]);
            boolean away = camera.depth(camera.getCenter().add(AXES[i])) < -1e-9;
            Color color = away ? AXIS_COLORS[i].deriveColor(0, 1, 1, 0.35) : AXIS_COLORS[i];
            double endX = originX + d[0] * AXES_LENGTH;
            double endY = originY + d[1] * AXES_LENGTH;
            gc.setStroke(color);
            gc.strokeLine(originX, originY, endX, endY);
            gc.setFill(color);
            gc.fillText(AXIS_NAMES[i], endX + d[0] * 6 - 3, endY + d[1] * 6 + 4);
        }
    }

    private void drawShip(Simulation simulation, Spacecraft ship, Color color) {
        if (simulation.hasCrashed(ship)) {
            drawWreck(ship);
        } else {
            drawSpacecraft(ship, color);
        }
    }

    private void clear() {
        gc.setFill(BACKGROUND_COLOR);
        gc.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
    }

    private void drawTrails(Simulation simulation, Spacecraft selectedShip, List<Spacecraft> visibleShips) {
        for (CelestialBody body : simulation.getCelestialBodies()) {
            Trail trail = simulation.getBodyTrail(body);
            if (trail != null) {
                // body trails are offsets from the parent the body orbits
                drawTrail(trail, simulation.getParent(body).getPosition(), body.getPosition(), BODY_TRAIL_COLOR);
            }
        }
        for (Spacecraft ship : visibleShips) {
            if (simulation.hasCrashed(ship)) {
                continue;
            }
            drawTrail(simulation.getShipTrail(ship), simulation.getReferenceBody(ship).getPosition(),
                    ship.getPosition(), ship == selectedShip ? SHIP_TRAIL_COLOR : OTHER_SHIP_TRAIL_COLOR);
        }
    }

    /**
     * Draws a trail whose points are offsets from origin, ending at the body's current position.
     */
    private void drawTrail(Trail trail, Vector3D origin, Vector3D current, Color color) {
        List<Vector3D> points = trail.getPoints();
        if (points.isEmpty()) {
            return;
        }
        int n = points.size() + 1;
        double[] xs = new double[n];
        double[] ys = new double[n];
        for (int i = 0; i < points.size(); i++) {
            Vector3D world = origin.add(points.get(i));
            xs[i] = camera.worldToScreenX(world);
            ys[i] = camera.worldToScreenY(world);
        }
        xs[n - 1] = camera.worldToScreenX(current);
        ys[n - 1] = camera.worldToScreenY(current);
        gc.setStroke(color);
        gc.setLineWidth(1.0);
        gc.strokePolyline(xs, ys, n);
    }

    private void drawPrediction(TrajectoryPredictor.Prediction prediction) {
        List<Vector3D> points = prediction.getPath();
        if (points.size() < 2) {
            return;
        }
        Vector3D origin = prediction.getReferenceBody().getPosition();
        double[] xs = new double[points.size()];
        double[] ys = new double[points.size()];
        for (int i = 0; i < points.size(); i++) {
            Vector3D world = origin.add(points.get(i));
            xs[i] = camera.worldToScreenX(world);
            ys[i] = camera.worldToScreenY(world);
        }
        gc.setStroke(PREDICTION_COLOR);
        gc.setLineWidth(1.0);
        gc.setLineDashes(6, 6);
        gc.strokePolyline(xs, ys, points.size());
        gc.setLineDashes((double[]) null);
    }

    private void drawBody(CelestialBody body, Color color) {
        double centerX = camera.worldToScreenX(body.getPosition());
        double centerY = camera.worldToScreenY(body.getPosition());
        double radius = Math.max(MIN_BODY_PIXELS, body.getRadius() * camera.getScale());
        gc.setFill(color);
        gc.fillOval(centerX - radius, centerY - radius, radius * 2, radius * 2);
    }

    private void drawWreck(Spacecraft ship) {
        double x = camera.worldToScreenX(ship.getPosition());
        double y = camera.worldToScreenY(ship.getPosition());
        double half = SHIP_SIZE * 0.5;
        gc.setStroke(WRECK_COLOR);
        gc.setLineWidth(2.0);
        gc.strokeLine(x - half, y - half, x + half, y + half);
        gc.strokeLine(x - half, y + half, x + half, y - half);
    }

    private void drawSpacecraft(Spacecraft ship, Color color) {
        double centerX = camera.worldToScreenX(ship.getPosition());
        double centerY = camera.worldToScreenY(ship.getPosition());
        // the nose points along the heading as the camera sees it (screen y runs down)
        double[] direction = camera.screenDirection(ship.getHeading());
        double heading = Math.atan2(direction[1], direction[0]);
        double[][] local = {
                { SHIP_SIZE, 0 },
                { -SHIP_SIZE * 0.6, -SHIP_SIZE * 0.5 },
                { -SHIP_SIZE * 0.6, SHIP_SIZE * 0.5 }
        };
        double cos = Math.cos(heading);
        double sin = Math.sin(heading);
        double[] xPoints = new double[3];
        double[] yPoints = new double[3];
        for (int i = 0; i < 3; i++) {
            xPoints[i] = centerX + local[i][0] * cos - local[i][1] * sin;
            yPoints[i] = centerY + local[i][0] * sin + local[i][1] * cos;
        }
        gc.setFill(color);
        gc.fillPolygon(xPoints, yPoints, 3);
    }

    public Camera getCamera() {
        return camera;
    }
}
