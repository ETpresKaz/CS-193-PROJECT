import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * SimulationApp class
 * JavaFX entry point, makes the simulation.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-11-27
 */

public class SimulationApp extends Application {
    private static final double WINDOW_WIDTH = 1200;
    private static final double WINDOW_HEIGHT = 800;
    private static final double TIME_STEP = TimeWarp.BASE_TIME_STEP;
    private static final int MAX_STEPS_PER_FRAME = 5000;
    private static final double VIEW_RADII = 4.0;
    private static final double PLANNER_X = WINDOW_WIDTH - 470;
    private static final double KEY_ZOOM_FACTOR = 1.25;
    private static final double SCROLL_ZOOM_SENSITIVITY = 0.005;
    private Simulation simulation;
    private String scenarioName;
    private Renderer renderer;
    private Canvas canvas;
    private double timeWarp;
    // 0 = the ship, 1..n = the celestial bodies in order
    private int cameraTarget = 0;
    private double timeAccumulator;
    private long lastFrameTime;
    private final Set<KeyCode> heldKeys = new HashSet<>();
    // target altitudes for the Hohmann planner, in km above the surface of the body being orbited
    private static final double[] TARGET_ALTITUDES_KM = {
            100, 200, 400, 1_000, 2_000, 5_000, 10_000, 20_000, 35_786, 100_000 };
    private int targetAltitudeIndex = 8;
    private static final double LUNAR_CAPTURE_ALTITUDE = 100_000;
    private static final int PREDICTION_INTERVAL_FRAMES = 6;
    private static final double MAX_PREDICTION_TIME = 30 * 86400.0;
    private static final double ESCAPE_PREDICTION_TIME = 10 * 86400.0;
    private boolean moonPlanner = false;
    private Autopilot autopilot;
    private String flashMessage;
    private long flashUntilNanos;
    private long lastNow;
    private boolean showPrediction = true;
    private TrajectoryPredictor.Prediction prediction;
    private int framesSincePrediction = 0;

    @Override
    public void start(Stage stage) {
        canvas = new Canvas(WINDOW_WIDTH, WINDOW_HEIGHT);
        StackPane root = new StackPane(canvas);
        Scene scene = new Scene(root, WINDOW_WIDTH, WINDOW_HEIGHT);
        stage.setTitle("Orbital Simulator");
        stage.setScene(scene);
        stage.setResizable(false);
        double halfView = Math.min(WINDOW_WIDTH, WINDOW_HEIGHT) / 2.0;
        double scale = halfView / (VIEW_RADII * Constants.EARTH_RADIUS);
        renderer = new Renderer(canvas, new Camera(scale, WINDOW_WIDTH, WINDOW_HEIGHT));
        loadScenario(Scenarios.lowOrbit(TIME_STEP), "Low orbit");
        lastFrameTime = 0;
        scene.setOnKeyPressed(this::handleKeyPressed);
        scene.setOnKeyReleased(this::handleKeyReleased);
        scene.setOnScroll(this::handleScroll);
        stage.focusedProperty().addListener((observable, wasFocused, isFocused) -> heldKeys.clear());
        AnimationTimer timer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                updateBurnMode();
                advanceSimulation(now);
                updateCamera();
                updatePrediction();
                renderer.render(simulation, showPrediction ? prediction : null);
                drawHud();
            }
        };
        timer.start();
        stage.show();
    }

    private void loadScenario(Simulation newSimulation, String name) {
        simulation = newSimulation;
        scenarioName = name;
        simulation.start();
        autopilot = null;
        prediction = null;
        setTimeWarp(TimeWarp.MIN_WARP);
        timeAccumulator = 0.0;
        if (cameraTarget > simulation.getCelestialBodies().size()) {
            cameraTarget = 0;
        }
    }

    private void setTimeWarp(double warp) {
        timeWarp = warp;
        simulation.setTimeStep(TimeWarp.timeStepFor(warp));
    }

    private void advanceSimulation(long now) {
        if (lastFrameTime == 0) {
            lastFrameTime = now;
            return;
        }
        double realSeconds = (now - lastFrameTime) / 1_000_000_000.0;
        lastFrameTime = now;
        lastNow = now;
        boolean flying = autopilotActive() && simulation.isRunning();
        if (flying) {
            // the autopilot picks the warp so the trip plays out in about a minute
            autopilot.frame(realSeconds);
            setTimeWarp(autopilot.getSuggestedWarp());
        }
        timeAccumulator += realSeconds * timeWarp;
        int steps = 0;
        while (steps < MAX_STEPS_PER_FRAME) {
            if (autopilotActive()) {
                autopilot.beforeStep();
                // burns need short steps to end on the right delta-v
                if (autopilot.getMaxTimeStep() < simulation.getTimeStep()) {
                    simulation.setTimeStep(autopilot.getMaxTimeStep());
                }
            }
            double dt = simulation.getTimeStep();
            if (timeAccumulator < dt) {
                break;
            }
            simulation.update();
            timeAccumulator -= dt;
            steps++;
        }
        if (steps == MAX_STEPS_PER_FRAME) {
            timeAccumulator = 0.0;
        }
        if (flying && !autopilotActive()) {
            // trip just finished (or aborted): back to real time
            setTimeWarp(TimeWarp.MIN_WARP);
            timeAccumulator = 0.0;
        }
    }

    private boolean autopilotActive() {
        return autopilot != null && autopilot.isActive();
    }

    /**
     * 8 / 9: start the trip, or cancel whichever trip is running.
     */
    private void toggleAutopilot(Autopilot.Mission mission) {
        if (autopilotActive()) {
            autopilot.cancel();
            setTimeWarp(TimeWarp.MIN_WARP);
            return;
        }
        String reason = Autopilot.whyCannotStart(mission, simulation);
        if (reason != null) {
            flash("Autopilot: " + reason);
            return;
        }
        simulation.start();
        autopilot = Autopilot.start(mission, simulation);
    }

    private void flash(String message) {
        flashMessage = message;
        flashUntilNanos = lastNow + 4_000_000_000L;
    }

    /**
     * Re-runs the coasting prediction a few times a second (it is too costly for every frame).
     */
    private void updatePrediction() {
        framesSincePrediction++;
        if (prediction != null && framesSincePrediction < PREDICTION_INTERVAL_FRAMES) {
            return;
        }
        framesSincePrediction = 0;
        if (simulation.hasCrashed()) {
            prediction = null;
            return;
        }
        OrbitalElements orbit = OrbitalElements.of(simulation.getShip(), simulation.getReferenceBody());
        double duration = orbit.isBound() ? Math.min(orbit.getPeriod() * 1.05, MAX_PREDICTION_TIME) : ESCAPE_PREDICTION_TIME;
        prediction = TrajectoryPredictor.predict(simulation, duration);
    }

    private CelestialBody moonOrNull() {
        List<CelestialBody> bodies = simulation.getCelestialBodies();
        return bodies.size() > 1 ? bodies.get(1) : null;
    }

    private void updateCamera() {
        Camera camera = renderer.getCamera();
        camera.setCenter(cameraTargetBody().getPosition());
    }

    private Body cameraTargetBody() {
        if (cameraTarget == 0) {
            return simulation.getShip();
        }
        return simulation.getCelestialBodies().get(cameraTarget - 1);
    }

    private void handleScroll(ScrollEvent event) {
        double deltaY = event.getDeltaY();
        if (deltaY != 0) {
            renderer.getCamera().zoomBy(Math.exp(deltaY * SCROLL_ZOOM_SENSITIVITY));
        }
    }

    private void updateBurnMode() {
        Spacecraft ship = simulation.getShip();
        if (autopilotActive()) {
            // the autopilot is flying
            return;
        } else if (simulation.hasCrashed()) {
            ship.setBurnMode(BurnMode.NONE);
        } else if (heldKeys.contains(KeyCode.W)) {
            ship.setBurnMode(BurnMode.PROGRADE);
        } else if (heldKeys.contains(KeyCode.S)) {
            ship.setBurnMode(BurnMode.RETROGRADE);
        } else if (heldKeys.contains(KeyCode.D)) {
            ship.setBurnMode(BurnMode.RADIAL_OUT);
        } else if (heldKeys.contains(KeyCode.A)) {
            ship.setBurnMode(BurnMode.RADIAL_IN);
        } else {
            ship.setBurnMode(BurnMode.NONE);
        }
    }

    private void drawHud() {
        Spacecraft ship = simulation.getShip();
        CelestialBody reference = simulation.getReferenceBody();
        double distance = ship.getPosition().distanceTo(reference.getPosition());
        double altitudeKm = (distance - reference.getRadius()) / 1000.0;
        // speed relative to the body being orbited, so a lunar orbit reads correctly
        double speed = ship.getVelocity().subtract(reference.getVelocity()).magnitude();
        Body target = cameraTargetBody();
        String cameraLabel = target == ship ? "following ship" : "centered on " + target.getName();

        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(Color.WHITE);
        gc.setFont(Font.font("Monospaced", 16));
        gc.fillText("Time warp: " + (long) timeWarp + "x  (Up / Down to change)", 16, 28);
        gc.fillText("Elapsed:   " + formatTime(simulation.getSimulationTime()), 16, 50);
        gc.fillText("Orbiting:  " + reference.getName(), 16, 72);
        gc.fillText(String.format("Altitude:  %.1f km", altitudeKm), 16, 94);
        gc.fillText(String.format("Speed:     %.1f m/s", speed), 16, 116);
        OrbitalElements orbit = OrbitalElements.of(ship, reference);
        gc.fillText("Apoapsis:  " + formatApsis(orbit.getApoapsis(), reference), 16, 138);
        gc.fillText("Periapsis: " + formatApsis(orbit.getPeriapsis(), reference), 16, 160);
        gc.fillText("Burn:      " + ship.getBurnMode(), 16, 182);
        gc.fillText(String.format("Delta-v:   %,.1f m/s this burn, %,.1f m/s total", ship.getBurnDeltaV(), ship.getTotalDeltaV()), 16, 204);
        gc.fillText("Scenario:  " + scenarioName, 16, 226);
        gc.fillText(String.format("Zoom:      %.2fx  Camera: %s", renderer.getCamera().getZoom(), cameraLabel), 16, 248);
        gc.fillText("W/S prograde/retrograde  D/A radial out/in  Space pause  1-5 scenario  8/9 autopilot", 16, 270);
        gc.fillText("Scroll or +/- zoom  R reset zoom  F camera  [ ] target  T planner  P path", 16, 292);
        if (simulation.hasCrashed()) {
            gc.setFill(Color.ORANGERED);
            gc.fillText("CRASHED into " + simulation.getCrashedInto().getName() + "  (press 1-5 to restart)", 16, 314);
        } else if (!simulation.isRunning()) {
            gc.fillText("PAUSED", 16, 314);
        }
        if (autopilot != null) {
            gc.setFill(autopilot.getPhase() == Autopilot.Phase.ABORTED ? Color.ORANGERED : Color.CYAN);
            gc.fillText("Autopilot: " + autopilot.getStatus()
                    + (autopilotActive() ? "  (press " + (autopilot.getMission() == Autopilot.Mission.TO_MOON ? 8 : 9) + " to cancel)" : ""), 16, 336);
        }
        if (flashMessage != null && lastNow < flashUntilNanos) {
            gc.setFill(Color.GOLD);
            gc.fillText(flashMessage, 16, 358);
        }
        double y = drawPlanner(gc, ship, reference, orbit);
        drawPredictionSummary(gc, y);
    }

    /**
     * @return the y position below the last line drawn
     */
    private double drawPlanner(GraphicsContext gc, Spacecraft ship, CelestialBody reference, OrbitalElements orbit) {
        CelestialBody moon = moonOrNull();
        if (moonPlanner && moon != null && reference == simulation.getEarth()) {
            return drawMoonPlanner(gc, ship, moon);
        }
        double x = PLANNER_X;
        double targetAltitudeKm = TARGET_ALTITUDES_KM[targetAltitudeIndex];
        gc.setFill(Color.WHITE);
        gc.fillText("Hohmann transfer planner" + (moon != null ? "  (T: Moon)" : ""), x, 28);
        gc.fillText(String.format("Target:    %,.0f km above %s", targetAltitudeKm, reference.getName()), x, 50);
        if (!orbit.isBound()) {
            gc.fillText("Not in orbit (escape trajectory)", x, 72);
            return 94;
        }
        double targetRadius = reference.getRadius() + targetAltitudeKm * 1000.0;
        HohmannTransfer transfer = HohmannTransfer.fromCurrentOrbit(ship, reference, targetRadius);
        double burn1 = transfer.departureDeltaVFrom(orbit.getSpeed());
        double burn2 = transfer.getArrivalDeltaV();
        gc.fillText("Burn 1:    " + formatBurn(burn1) + " now", x, 72);
        gc.fillText("Burn 2:    " + formatBurn(burn2) + " at arrival", x, 94);
        gc.fillText(String.format("Total:     %.1f m/s", Math.abs(burn1) + Math.abs(burn2)), x, 116);
        gc.fillText("Transfer:  " + formatTime(transfer.getTransferTime()), x, 138);
        gc.fillText(String.format("Eccentricity: %.3f", orbit.getEccentricity()), x, 160);
        if (orbit.getEccentricity() > 0.01) {
            gc.fillText("Most accurate at periapsis/apoapsis", x, 182);
            return 204;
        }
        return 182;
    }

    private double drawMoonPlanner(GraphicsContext gc, Spacecraft ship, CelestialBody moon) {
        double x = PLANNER_X;
        LunarTransfer plan = LunarTransfer.plan(ship, simulation.getEarth(), moon, LUNAR_CAPTURE_ALTITUDE);
        gc.setFill(Color.WHITE);
        gc.fillText("Moon transfer planner  (T: orbit)", x, 28);
        gc.fillText(String.format("Moon lead: %.1f deg now, %.1f needed",
                Math.toDegrees(plan.getCurrentPhase()), Math.toDegrees(plan.getRequiredPhase())), x, 50);
        double startIn = plan.getTimeToBurnStart();
        if (Double.isInfinite(startIn)) {
            gc.fillText("Start burn in: never", x, 72);
        } else if (startIn > 0) {
            gc.fillText("Start burn in: " + formatTime(startIn), x, 72);
        } else {
            gc.setFill(Color.LIMEGREEN);
            gc.fillText("BURN PROGRADE NOW", x, 72);
            gc.setFill(Color.WHITE);
        }
        gc.fillText(String.format("Burn 1:    %s (%.0f s)", formatBurn(plan.getDepartureDeltaV()),
                Spacecraft.burnDuration(plan.getDepartureDeltaV())), x, 94);
        gc.fillText(String.format("Cut engine at apoapsis %,.0f km", (plan.getTargetApoapsis() - simulation.getEarth().getRadius()) / 1000.0), x, 116);
        gc.fillText("Coast:     " + formatTime(plan.getTransferTime()), x, 138);
        gc.fillText(String.format("Arrive at: %.0f m/s vs Moon, aim %,.0f km inside", plan.getArrivalSpeed(),
                plan.getAimOffset() / 1000.0), x, 160);
        gc.fillText(String.format("Capture:   %.1f m/s retrograde at %.0f km", plan.getCaptureDeltaV(),
                LUNAR_CAPTURE_ALTITUDE / 1000.0), x, 182);
        return 204;
    }

    private void drawPredictionSummary(GraphicsContext gc, double y) {
        CelestialBody moon = moonOrNull();
        if (prediction == null || !showPrediction) {
            return;
        }
        double x = PLANNER_X;
        if (prediction.getCrashBody() != null) {
            gc.setFill(Color.ORANGERED);
            gc.fillText("Predicted impact: " + prediction.getCrashBody().getName() + " in "
                    + formatTime(prediction.getCrashTime()), x, y + 22);
            return;
        }
        if (moon != null) {
            gc.setFill(Color.rgb(255, 170, 60));
            gc.fillText(String.format("Closest to Moon: %,.0f km in %s", prediction.getClosestApproach(moon) / 1000.0,
                    formatTime(prediction.getClosestApproachTime(moon))), x, y + 22);
        }
    }

    private String formatBurn(double deltaV) {
        return String.format("%.1f m/s %s", Math.abs(deltaV), deltaV >= 0 ? "prograde" : "retrograde");
    }

    private String formatApsis(double radius, CelestialBody reference) {
        if (Double.isInfinite(radius)) {
            return "escape";
        }
        return String.format("%,.1f km", (radius - reference.getRadius()) / 1000.0);
    }

    private String formatTime(double totalSeconds) {
        long seconds = (long) totalSeconds;
        long days = seconds / 86400;
        long hours = (seconds % 86400) / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;
        return String.format("%dd %02d:%02d:%02d", days, hours, minutes, secs);
    }

    private void handleKeyReleased(KeyEvent event) {
        heldKeys.remove(event.getCode());
    }

    private void handleKeyPressed(KeyEvent event) {
        heldKeys.add(event.getCode());
        switch (event.getCode()) {
            case SPACE:
                if (simulation.isRunning()) {
                    simulation.pause();
                } else {
                    simulation.start();
                }
                break;
            case DIGIT1:
            case NUMPAD1:
                loadScenario(Scenarios.lowOrbit(TIME_STEP), "Low orbit");
                break;
            case DIGIT2:
            case NUMPAD2:
                loadScenario(Scenarios.ellipticalOrbit(TIME_STEP), "Elliptical orbit");
                break;
            case DIGIT3:
            case NUMPAD3:
                loadScenario(Scenarios.highOrbit(TIME_STEP), "High orbit");
                break;
            case DIGIT4:
            case NUMPAD4:
                loadScenario(Scenarios.earthMoon(TIME_STEP), "Earth and Moon");
                break;
            case DIGIT5:
            case NUMPAD5:
                loadScenario(Scenarios.lunarOrbit(TIME_STEP), "Lunar orbit");
                break;
            case DIGIT8:
            case NUMPAD8:
                toggleAutopilot(Autopilot.Mission.TO_MOON);
                break;
            case DIGIT9:
            case NUMPAD9:
                toggleAutopilot(Autopilot.Mission.TO_EARTH);
                break;
            case UP:
            case DOWN:
                if (autopilotActive()) {
                    flash("Time warp is set by the autopilot");
                } else if (event.getCode() == KeyCode.UP) {
                    setTimeWarp(TimeWarp.faster(timeWarp));
                } else {
                    setTimeWarp(TimeWarp.slower(timeWarp));
                }
                break;
            case EQUALS:
            case PLUS:
            case ADD:
                renderer.getCamera().zoomBy(KEY_ZOOM_FACTOR);
                break;
            case MINUS:
            case SUBTRACT:
                renderer.getCamera().zoomBy(1.0 / KEY_ZOOM_FACTOR);
                break;
            case R:
                renderer.getCamera().resetZoom();
                break;
            case OPEN_BRACKET:
                targetAltitudeIndex = Math.max(0, targetAltitudeIndex - 1);
                break;
            case CLOSE_BRACKET:
                targetAltitudeIndex = Math.min(TARGET_ALTITUDES_KM.length - 1, targetAltitudeIndex + 1);
                break;
            case T:
                moonPlanner = !moonPlanner;
                break;
            case P:
                showPrediction = !showPrediction;
                break;
            case F:
                cameraTarget = (cameraTarget + 1) % (simulation.getCelestialBodies().size() + 1);
                break;
            default:
                break;
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
