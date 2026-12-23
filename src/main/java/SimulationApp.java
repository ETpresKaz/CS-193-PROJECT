import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * SimulationApp class
 * JavaFX entry point, makes the simulation.
 *
 * The camera is always focused on one thing: a ship, a planet or a moon. The
 * keys only fly a ship while it is focused, and a ship is only drawn while it
 * is focused or flying a transfer. "/" opens a search bar to focus anything;
 * T (with a ship focused) opens one to plan a Hohmann transfer, and G has the
 * autopilot fly it. Keys 1 to 5 launch ships S1 to S5 around Earth (higher
 * number, higher orbit), or bring one back to its orbit.
 *
 * A math panel sits to the right of the view (the window is wider; the view
 * keeps its size) and shows the equations behind what is on screen with the
 * real numbers in: the focused ship's orbit or the focused body, the T plan,
 * and the autopilot's latest calculations.
 * @author Ethan Kazenske
 * @version 2.0
 * @since 2026-11-27
 */

public class SimulationApp extends Application {
    private static final double WINDOW_WIDTH = 1200;
    private static final double WINDOW_HEIGHT = 800;
    private static final double MATH_PANEL_WIDTH = 480;
    private static final double MATH_FONT_SIZE = 12;
    private static final double MATH_LINE_HEIGHT = 15;
    private static final double TIME_STEP = TimeWarp.BASE_TIME_STEP;
    private static final int MAX_STEPS_PER_FRAME = 5000;
    private static final double VIEW_RADII = 4.0;
    private static final double PLANNER_X = WINDOW_WIDTH - 470;
    private static final double KEY_ZOOM_FACTOR = 1.25;
    private static final double SCROLL_ZOOM_SENSITIVITY = 0.005;
    // dragging the mouse 1 pixel turns the camera this far round its focus
    private static final double DRAG_ROTATE_SENSITIVITY = Math.toRadians(0.4);
    private static final int PREDICTION_INTERVAL_FRAMES = 6;
    private static final double MAX_PREDICTION_TIME = 30 * 86400.0;
    private static final double ESCAPE_PREDICTION_TIME = 10 * 86400.0;
    private static final int MAX_SUGGESTIONS_SHOWN = 8;
    private static final double SUGGESTION_ROW_HEIGHT = 24;

    private enum SearchMode { NONE, FOCUS, TRANSFER }

    private Simulation simulation;
    private Renderer renderer;
    private Canvas canvas;
    private Canvas mathCanvas;
    private int mathColumns;
    // the T plan worked out this frame (shared by the plan box and the math panel)
    private TransferPlanner.Plan currentPlan;
    private String currentPlanError;
    private double timeWarp;
    private double timeAccumulator;
    private long lastFrameTime;
    // where the last mouse drag event was, to turn the camera by how far it moved
    private double dragX;
    private double dragY;
    private final Set<KeyCode> heldKeys = new HashSet<>();
    // what the camera follows; a ship here is the ship the keys fly
    private Body focus;
    // each ship can have its own autopilot flying it
    private final Map<Spacecraft, Autopilot> autopilots = new IdentityHashMap<>();
    // course correction searches run here, so the window keeps drawing while one works
    private final ExecutorService searches = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "course-correction-search");
        thread.setDaemon(true);
        return thread;
    });
    // true while an autopilot is choosing the time warp
    private boolean autopilotWarp = false;
    private String flashMessage;
    private long flashUntilNanos;
    private long lastNow;
    private boolean showPrediction = true;
    private TrajectoryPredictor.Prediction prediction;
    private int framesSincePrediction = 0;
    // the transfer typed into the T search, recalculated every frame for transferShip
    private String transferQuery;
    private Spacecraft transferShip;

    // search bar
    private SearchMode searchMode = SearchMode.NONE;
    private VBox searchBox;
    private Label searchTitle;
    private TextField searchField;
    private ListView<Suggestion> suggestionList;
    // the key that opened the search also types a character; drop it
    private boolean swallowNextTyped = false;

    @Override
    public void stop() {
        searches.shutdownNow();
    }

    @Override
    public void start(Stage stage) {
        canvas = new Canvas(WINDOW_WIDTH, WINDOW_HEIGHT);
        canvas.setFocusTraversable(true);
        StackPane view = new StackPane(canvas, buildSearchBox());
        view.setMinSize(WINDOW_WIDTH, WINDOW_HEIGHT);
        view.setMaxSize(WINDOW_WIDTH, WINDOW_HEIGHT);
        // the math panel goes beside the view, not over it
        mathCanvas = new Canvas(MATH_PANEL_WIDTH, WINDOW_HEIGHT);
        Text sample = new Text("M");
        sample.setFont(Font.font("Monospaced", MATH_FONT_SIZE));
        mathColumns = Math.max(20, (int) ((MATH_PANEL_WIDTH - 28) / sample.getLayoutBounds().getWidth()));
        HBox root = new HBox(view, mathCanvas);
        Scene scene = new Scene(root, WINDOW_WIDTH + MATH_PANEL_WIDTH, WINDOW_HEIGHT);
        stage.setTitle("Orbital Simulator");
        stage.setScene(scene);
        stage.setResizable(false);
        double halfView = Math.min(WINDOW_WIDTH, WINDOW_HEIGHT) / 2.0;
        double scale = halfView / (VIEW_RADII * Constants.EARTH_RADIUS);
        renderer = new Renderer(canvas, new Camera(scale, WINDOW_WIDTH, WINDOW_HEIGHT));
        simulation = Scenarios.solarSystem(TIME_STEP);
        setTimeWarp(TimeWarp.MIN_WARP);
        simulation.start();
        setFocus(Scenarios.launchShip(simulation, 1));
        lastFrameTime = 0;
        scene.setOnKeyPressed(this::handleKeyPressed);
        scene.setOnKeyReleased(this::handleKeyReleased);
        scene.setOnScroll(this::handleScroll);
        view.setOnMousePressed(this::handleMousePressed);
        view.setOnMouseDragged(this::handleMouseDragged);
        stage.focusedProperty().addListener((observable, wasFocused, isFocused) -> heldKeys.clear());
        AnimationTimer timer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                updateBurnMode();
                advanceSimulation(now);
                updateCamera();
                updatePrediction();
                Spacecraft ship = focusedShip();
                List<Spacecraft> visible = Focus.visibleShips(simulation.getShips(), focus, SimulationApp.this::autopilotActive,
                        other -> renderer.getCamera().isOnScreen(other.getPosition(), 20));
                renderer.render(simulation, showPrediction && ship != null ? prediction : null, ship, visible);
                drawHud();
                drawMathPanel();
            }
        };
        timer.start();
        stage.show();
        canvas.requestFocus();
    }

    // ---------- search bar ----------

    private VBox buildSearchBox() {
        searchTitle = new Label();
        searchTitle.setTextFill(Color.WHITE);
        searchTitle.setFont(Font.font("Monospaced", 14));
        searchField = new TextField();
        searchField.setFont(Font.font("Monospaced", 15));
        searchField.setFocusTraversable(false);
        suggestionList = new ListView<>();
        suggestionList.setFocusTraversable(false);
        suggestionList.setFixedCellSize(SUGGESTION_ROW_HEIGHT);
        suggestionList.setStyle("-fx-control-inner-background: #1c1c26; -fx-font-family: Monospaced;");
        searchBox = new VBox(6, searchTitle, searchField, suggestionList);
        searchBox.setPadding(new Insets(10));
        searchBox.setMaxWidth(520);
        searchBox.setMaxHeight(Region.USE_PREF_SIZE);
        searchBox.setStyle("-fx-background-color: rgba(20, 20, 32, 0.94); -fx-background-radius: 8;");
        StackPane.setAlignment(searchBox, Pos.TOP_CENTER);
        StackPane.setMargin(searchBox, new Insets(80, 0, 0, 0));
        searchBox.setVisible(false);

        searchField.textProperty().addListener((observable, before, after) -> refreshSuggestions());
        searchField.addEventFilter(KeyEvent.KEY_TYPED, event -> {
            if (swallowNextTyped) {
                swallowNextTyped = false;
                event.consume();
            }
        });
        // filter, so Tab and the arrows don't move focus or the caret
        searchField.addEventFilter(KeyEvent.KEY_PRESSED, this::handleSearchKey);
        suggestionList.setOnMouseClicked(event -> {
            Suggestion picked = suggestionList.getSelectionModel().getSelectedItem();
            if (event.getButton() == MouseButton.PRIMARY && picked != null) {
                submitSearch(picked.name());
            }
        });
        return searchBox;
    }

    private void openSearch(SearchMode mode) {
        searchMode = mode;
        heldKeys.clear();
        if (mode == SearchMode.FOCUS) {
            searchTitle.setText("Focus on  (Enter to focus, Tab to fill in, Esc to close)");
            searchField.setPromptText("Earth, Moon, Jupiter, Ship...");
        } else {
            searchTitle.setText("Hohmann transfer for " + focusedShip().getName() + " from "
                    + simulation.getReferenceBody(focusedShip()).getName());
            searchField.setPromptText("a body, or an altitude like 35786 km");
        }
        swallowNextTyped = true;
        searchField.clear();
        refreshSuggestions();
        searchBox.setVisible(true);
        searchField.requestFocus();
    }

    private void closeSearch() {
        searchMode = SearchMode.NONE;
        searchBox.setVisible(false);
        swallowNextTyped = false;
        canvas.requestFocus();
    }

    private void refreshSuggestions() {
        if (searchMode == SearchMode.NONE) {
            return;
        }
        String query = searchField.getText();
        List<Suggestion> suggestions = searchMode == SearchMode.FOCUS
                ? Focus.searchSuggestions(simulation, query)
                : TransferPlanner.suggestions(simulation, focusedShip(), query);
        suggestionList.getItems().setAll(suggestions);
        int rows = Math.max(1, Math.min(MAX_SUGGESTIONS_SHOWN, suggestions.size()));
        suggestionList.setPrefHeight(rows * SUGGESTION_ROW_HEIGHT + 4);
        if (!suggestions.isEmpty()) {
            suggestionList.getSelectionModel().select(0);
            suggestionList.scrollTo(0);
        }
    }

    private void handleSearchKey(KeyEvent event) {
        switch (event.getCode()) {
            case ESCAPE:
                closeSearch();
                event.consume();
                break;
            case UP:
            case DOWN:
                moveSelection(event.getCode() == KeyCode.UP ? -1 : 1);
                event.consume();
                break;
            case TAB:
                Suggestion selected = suggestionList.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    searchField.setText(selected.name());
                    searchField.positionCaret(selected.name().length());
                }
                event.consume();
                break;
            case ENTER:
                Suggestion choice = suggestionList.getSelectionModel().getSelectedItem();
                String typed = searchField.getText().trim();
                // an exact typed name or altitude wins over the highlighted suggestion
                boolean typedIsExact = searchMode == SearchMode.FOCUS
                        ? Focus.find(simulation, typed) != null
                        : choice == null || choice.name().equalsIgnoreCase(typed);
                submitSearch(typedIsExact || choice == null ? typed : choice.name());
                event.consume();
                break;
            default:
                break;
        }
    }

    private void moveSelection(int step) {
        int count = suggestionList.getItems().size();
        if (count == 0) {
            return;
        }
        int index = suggestionList.getSelectionModel().getSelectedIndex();
        int next = Math.max(0, Math.min(count - 1, index + step));
        suggestionList.getSelectionModel().select(next);
        suggestionList.scrollTo(Math.max(0, next - MAX_SUGGESTIONS_SHOWN + 1));
    }

    private void submitSearch(String text) {
        SearchMode mode = searchMode;
        closeSearch();
        if (text == null || text.isBlank()) {
            return;
        }
        if (mode == SearchMode.FOCUS) {
            Body target = Focus.find(simulation, text);
            if (target == null) {
                flash("Nothing called \"" + text + "\"");
            } else {
                setFocus(target);
            }
        } else if (mode == SearchMode.TRANSFER && focusedShip() != null) {
            transferQuery = text;
            transferShip = focusedShip();
        }
    }

    // ---------- focus ----------

    private Spacecraft focusedShip() {
        return Focus.ship(focus);
    }

    /**
     * Moves the camera to a ship or body and zooms to fit it.
     */
    private void setFocus(Body target) {
        focus = target;
        prediction = null;
        framesSincePrediction = 0;
        if (transferShip != null && transferShip != target) {
            transferQuery = null;
            transferShip = null;
        }
        Camera camera = renderer.getCamera();
        camera.setCenter(target.getPosition());
        if (target instanceof CelestialBody body) {
            camera.setViewRadius(VIEW_RADII * body.getRadius());
        } else {
            // a ship: fit the body it orbits, and far enough out to see that body from the ship
            CelestialBody reference = simulation.getReferenceBody((Spacecraft) target);
            double distance = target.getPosition().distanceTo(reference.getPosition());
            camera.setViewRadius(Math.max(VIEW_RADII * reference.getRadius(), 1.3 * distance));
        }
    }

    private void updateCamera() {
        renderer.getCamera().setCenter(focus.getPosition());
    }

    // ---------- simulation ----------

    /**
     * 1 to 5: launch ship S1 to S5 around Earth, or bring it back to its orbit there.
     */
    private void launchShip(int number) {
        Spacecraft existing = simulation.getShip(Scenarios.shipName(number));
        if (existing != null) {
            Autopilot pilot = autopilots.remove(existing);
            if (pilot != null) {
                pilot.cancel();
            }
            if (transferShip == existing) {
                transferQuery = null;
                transferShip = null;
            }
        }
        Spacecraft ship = Scenarios.launchShip(simulation, number);
        simulation.start();
        setFocus(ship);
        flash(String.format("%s %s a %,.0f km orbit around Earth", ship.getName(),
                existing == null ? "launched into" : "back in", Scenarios.SHIP_ALTITUDES[number - 1] / 1000));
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
        if (simulation.isRunning()) {
            for (Autopilot pilot : autopilots.values()) {
                pilot.frame(realSeconds);
            }
            // the focused ship's autopilot picks the warp, or else any running one,
            // so the trip plays out in about a minute
            Autopilot pacing = pacingAutopilot();
            if (pacing != null) {
                setTimeWarp(pacing.getSuggestedWarp());
                autopilotWarp = true;
            }
        }
        timeAccumulator += realSeconds * timeWarp;
        int steps = 0;
        while (steps < MAX_STEPS_PER_FRAME) {
            double dt = TimeWarp.timeStepFor(timeWarp);
            boolean thinking = false;
            for (Autopilot pilot : autopilots.values()) {
                if (pilot.isActive()) {
                    pilot.beforeStep();
                    thinking |= pilot.isThinking();
                    // burns need short steps to end on the right delta-v
                    dt = Math.min(dt, pilot.getMaxTimeStep());
                }
            }
            if (thinking) {
                // a course correction is being worked out for this very moment: hold time
                // still until it is ready (the window keeps drawing meanwhile)
                timeAccumulator = 0.0;
                break;
            }
            simulation.setTimeStep(dt);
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
        if (autopilotWarp && pacingAutopilot() == null) {
            // every trip finished (or aborted): back to real time
            autopilotWarp = false;
            setTimeWarp(TimeWarp.MIN_WARP);
            timeAccumulator = 0.0;
        }
    }

    private Autopilot pacingAutopilot() {
        Spacecraft ship = focusedShip();
        if (ship != null && autopilotActive(ship)) {
            return autopilots.get(ship);
        }
        for (Autopilot pilot : autopilots.values()) {
            if (pilot.isActive()) {
                return pilot;
            }
        }
        return null;
    }

    private boolean autopilotActive(Spacecraft ship) {
        Autopilot pilot = ship == null ? null : autopilots.get(ship);
        return pilot != null && pilot.isActive();
    }

    /**
     * G: the autopilot flies the focused ship's transfer from the T search, or
     * cancels the trip if one is running.
     */
    private void go() {
        Spacecraft ship = focusedShip();
        if (ship == null) {
            flash("Focus on a ship first (press / to search)");
            return;
        }
        if (autopilotActive(ship)) {
            autopilots.get(ship).cancel();
            return;
        }
        if (transferQuery == null || transferShip != ship) {
            flash("Pick a transfer with T first");
            return;
        }
        TransferPlanner.Plan plan;
        try {
            plan = TransferPlanner.plan(simulation, ship, transferQuery);
        } catch (IllegalArgumentException e) {
            flash(e.getMessage());
            return;
        }
        String reason = Autopilot.whyCannotFly(plan, simulation, ship);
        if (reason != null) {
            flash("Autopilot: " + reason);
            return;
        }
        simulation.start();
        Autopilot pilot = Autopilot.fly(plan, simulation, ship);
        pilot.searchInBackground(searches);
        autopilots.put(ship, pilot);
        // the autopilot's status line takes over from the plan
        transferQuery = null;
        transferShip = null;
    }

    private void flash(String message) {
        flashMessage = message;
        flashUntilNanos = lastNow + 4_000_000_000L;
    }

    /**
     * Re-runs the focused ship's coasting prediction a few times a second (it is too costly for every frame).
     */
    private void updatePrediction() {
        Spacecraft ship = focusedShip();
        if (ship == null || !showPrediction || simulation.hasCrashed(ship)) {
            prediction = null;
            return;
        }
        framesSincePrediction++;
        if (prediction != null && framesSincePrediction < PREDICTION_INTERVAL_FRAMES) {
            return;
        }
        framesSincePrediction = 0;
        OrbitalElements orbit = OrbitalElements.of(ship, simulation.getReferenceBody(ship));
        double duration = orbit.isBound() ? Math.min(orbit.getPeriod() * 1.05, MAX_PREDICTION_TIME) : ESCAPE_PREDICTION_TIME;
        prediction = TrajectoryPredictor.predict(simulation, ship, duration);
    }

    private void handleMousePressed(MouseEvent event) {
        dragX = event.getX();
        dragY = event.getY();
        if (searchMode == SearchMode.NONE) {
            canvas.requestFocus();
        }
    }

    /**
     * Dragging orbits the camera round whatever it is focused on: sideways swings
     * it round, up and down tilts it between looking down from above and looking edge-on.
     */
    private void handleMouseDragged(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY || searchMode != SearchMode.NONE) {
            return;
        }
        double dx = event.getX() - dragX;
        double dy = event.getY() - dragY;
        dragX = event.getX();
        dragY = event.getY();
        renderer.getCamera().rotateBy(-dx * DRAG_ROTATE_SENSITIVITY, dy * DRAG_ROTATE_SENSITIVITY);
    }

    private void handleScroll(ScrollEvent event) {
        double deltaY = event.getDeltaY();
        if (deltaY != 0) {
            renderer.getCamera().zoomBy(Math.exp(deltaY * SCROLL_ZOOM_SENSITIVITY));
        }
    }

    /**
     * WASD only fly the focused ship. Ships nobody is flying coast with the engine off.
     */
    private void updateBurnMode() {
        Spacecraft flown = focusedShip();
        for (Spacecraft ship : simulation.getShips()) {
            if (autopilotActive(ship)) {
                continue;
            }
            BurnMode mode = BurnMode.NONE;
            if (ship == flown && !simulation.hasCrashed(ship) && searchMode == SearchMode.NONE) {
                if (heldKeys.contains(KeyCode.W)) {
                    mode = BurnMode.PROGRADE;
                } else if (heldKeys.contains(KeyCode.S)) {
                    mode = BurnMode.RETROGRADE;
                } else if (heldKeys.contains(KeyCode.D)) {
                    mode = BurnMode.RADIAL_OUT;
                } else if (heldKeys.contains(KeyCode.A)) {
                    mode = BurnMode.RADIAL_IN;
                } else if (heldKeys.contains(KeyCode.Q)) {
                    mode = BurnMode.NORMAL;
                } else if (heldKeys.contains(KeyCode.E)) {
                    mode = BurnMode.ANTI_NORMAL;
                }
            }
            ship.setBurnMode(mode);
        }
    }

    // ---------- HUD ----------

    private void drawHud() {
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(Color.WHITE);
        gc.setFont(Font.font("Monospaced", 16));
        gc.fillText("Time warp: " + (long) timeWarp + "x  (Up / Down to change)", 16, 28);
        gc.fillText("Elapsed:   " + Format.duration(simulation.getSimulationTime()), 16, 50);
        gc.fillText("Focus:     " + focus.getName() + " (" + Focus.describe(simulation, focus) + ")", 16, 72);
        Spacecraft ship = focusedShip();
        double y = ship != null ? drawShipInfo(gc, ship) : drawBodyInfo(gc, (CelestialBody) focus);
        gc.setFill(Color.WHITE);
        Camera camera = renderer.getCamera();
        gc.fillText(String.format("Zoom:      %.3gx   View: %.0f° up, %.0f° round   Ships: %d", camera.getZoom(),
                Math.toDegrees(camera.getElevation()), Math.toDegrees(camera.getAzimuth()), simulation.getShips().size()), 16, y);
        gc.fillText("1-5 launch/return S1-S5  / search & focus  N next ship  F next target", 16, y + 22);
        gc.fillText("Ship focused: W/S/D/A/Q/E burn  T plan transfer  G autopilot go  |  Space pause  P path  R zoom", 16, y + 44);
        gc.fillText("Drag the mouse to turn the view round the focus  V view from above", 16, y + 66);
        y += 88;
        if (simulation.allShipsCrashed()) {
            gc.setFill(Color.ORANGERED);
            gc.fillText("Every ship has crashed  (press 1-5 to bring one back)", 16, y);
        } else if (!simulation.isRunning()) {
            gc.fillText("PAUSED", 16, y);
        }
        y += 22;
        Autopilot autopilot = ship == null ? null : autopilots.get(ship);
        if (autopilot != null) {
            gc.setFill(autopilot.getPhase() == Autopilot.Phase.ABORTED ? Color.ORANGERED : Color.CYAN);
            gc.fillText("Autopilot: " + autopilot.getStatus()
                    + (autopilotActive(ship) ? "  (G to cancel)" : ""), 16, y);
            y += 22;
        }
        if (flashMessage != null && lastNow < flashUntilNanos) {
            gc.setFill(Color.GOLD);
            gc.fillText(flashMessage, 16, y);
        }
        double plannerY = drawTransferPlan(gc);
        drawPredictionSummary(gc, plannerY);
    }

    /**
     * @return the y position below the last line drawn
     */
    private double drawShipInfo(GraphicsContext gc, Spacecraft ship) {
        if (simulation.hasCrashed(ship)) {
            gc.setFill(Color.ORANGERED);
            gc.fillText("CRASHED into " + simulation.getCrashedInto(ship).getName(), 16, 94);
            return 116;
        }
        CelestialBody reference = simulation.getReferenceBody(ship);
        double distance = ship.getPosition().distanceTo(reference.getPosition());
        // speed relative to the body being orbited, so a lunar orbit reads correctly
        double speed = ship.getVelocity().subtract(reference.getVelocity()).magnitude();
        OrbitalElements orbit = OrbitalElements.of(ship, reference);
        gc.fillText("Orbiting:  " + reference.getName(), 16, 94);
        gc.fillText(String.format("Altitude:  %,.1f km", (distance - reference.getRadius()) / 1000.0), 16, 116);
        gc.fillText(String.format("Speed:     %,.1f m/s", speed), 16, 138);
        gc.fillText("Apoapsis:  " + formatApsis(orbit.getApoapsis(), reference), 16, 160);
        gc.fillText("Periapsis: " + formatApsis(orbit.getPeriapsis(), reference), 16, 182);
        gc.fillText(String.format("Tilt:      %.2f° from the ecliptic", Math.toDegrees(orbit.getInclination())), 16, 204);
        gc.fillText("Burn:      " + ship.getBurnMode(), 16, 226);
        gc.fillText(String.format("Delta-v:   %,.1f m/s this burn, %,.1f m/s total", ship.getBurnDeltaV(), ship.getTotalDeltaV()), 16, 248);
        return 270;
    }

    private double drawBodyInfo(GraphicsContext gc, CelestialBody body) {
        gc.fillText(String.format("Mass:      %.4g kg", body.getMass()), 16, 94);
        gc.fillText(String.format("Radius:    %,.1f km", body.getRadius() / 1000.0), 16, 116);
        CelestialBody parent = simulation.getParent(body);
        if (parent == null) {
            gc.fillText("Orbits:    nothing (center of the system)", 16, 138);
            return 160;
        }
        double distance = body.getPosition().distanceTo(parent.getPosition());
        double speed = body.getVelocity().subtract(parent.getVelocity()).magnitude();
        OrbitalElements orbit = OrbitalElements.of(body, parent);
        gc.fillText("Orbits:    " + parent.getName(), 16, 138);
        gc.fillText(String.format("Distance:  %,.0f km", distance / 1000.0), 16, 160);
        gc.fillText(String.format("Speed:     %,.1f m/s", speed), 16, 182);
        gc.fillText("Period:    " + (orbit.isBound() ? Format.duration(orbit.getPeriod()) : "unbound"), 16, 204);
        int moons = simulation.getChildren(body).size();
        gc.fillText("Orbited by: " + moons + (moons == 1 ? " body" : " bodies"), 16, 226);
        return 248;
    }

    /**
     * The plan from the T search, recalculated every frame so the window counts down.
     * @return the y position below the last line drawn
     */
    private double drawTransferPlan(GraphicsContext gc) {
        double x = PLANNER_X;
        currentPlan = null;
        currentPlanError = null;
        if (transferQuery == null || transferShip == null || transferShip != focusedShip()) {
            return 0;
        }
        gc.setFill(Color.WHITE);
        gc.fillText("Hohmann transfer: \"" + transferQuery + "\"  (G go, Esc clears)", x, 28);
        double y = 50;
        try {
            currentPlan = TransferPlanner.plan(simulation, transferShip, transferQuery);
            for (TransferPlanner.Line line : currentPlan.getLines()) {
                gc.setFill(line.highlight() ? Color.LIMEGREEN : Color.WHITE);
                gc.fillText(line.text(), x, y);
                y += 22;
            }
        } catch (IllegalArgumentException e) {
            currentPlanError = e.getMessage();
            gc.setFill(Color.ORANGE);
            gc.fillText(e.getMessage(), x, y);
            y += 22;
        }
        return y;
    }

    // ---------- math panel ----------

    /**
     * The panel to the right of the view: the math behind what is on screen.
     */
    private void drawMathPanel() {
        GraphicsContext gc = mathCanvas.getGraphicsContext2D();
        double width = mathCanvas.getWidth();
        double height = mathCanvas.getHeight();
        gc.setFill(Color.rgb(14, 16, 26));
        gc.fillRect(0, 0, width, height);
        gc.setStroke(Color.rgb(70, 80, 110));
        gc.setLineWidth(2);
        gc.strokeLine(1, 0, 1, height);
        gc.setFill(Color.WHITE);
        gc.setFont(Font.font("Monospaced", FontWeight.BOLD, 15));
        gc.fillText("Math", 14, 24);
        gc.setFill(Color.rgb(140, 150, 175));
        gc.setFont(Font.font("Monospaced", MATH_FONT_SIZE));
        gc.fillText("the calculations behind what is on screen", 60, 24);

        Spacecraft ship = focusedShip();
        Autopilot autopilot = ship == null ? null : autopilots.get(ship);
        List<MathSheet.Section> sections = MathSheet.build(simulation, focus, currentPlan, currentPlanError, autopilot);
        double y = 50;
        double bottom = height - 10;
        Font titleFont = Font.font("Monospaced", FontWeight.BOLD, 13);
        Font lineFont = Font.font("Monospaced", MATH_FONT_SIZE);
        for (MathSheet.Section section : sections) {
            if (y > bottom) {
                break;
            }
            gc.setFont(titleFont);
            gc.setFill(Color.CYAN);
            gc.fillText(section.title(), 14, y);
            y += MATH_LINE_HEIGHT + 3;
            gc.setFont(lineFont);
            for (String line : section.lines()) {
                // autopilot log entries start with their time in brackets
                gc.setFill(line.startsWith("[") ? Color.GOLD : Color.rgb(220, 225, 235));
                for (String piece : MathSheet.wrap(line, mathColumns)) {
                    if (y > bottom) {
                        gc.setFill(Color.GRAY);
                        gc.fillText("...", 14, bottom + 4);
                        return;
                    }
                    gc.fillText(piece, 14, y);
                    y += MATH_LINE_HEIGHT;
                }
            }
            y += 10;
        }
    }

    private void drawPredictionSummary(GraphicsContext gc, double y) {
        Spacecraft ship = focusedShip();
        if (prediction == null || ship == null) {
            return;
        }
        double x = PLANNER_X;
        if (prediction.getCrashBody() != null) {
            gc.setFill(Color.ORANGERED);
            gc.fillText("Predicted impact: " + prediction.getCrashBody().getName() + " in "
                    + Format.duration(prediction.getCrashTime()), x, y + 22);
            return;
        }
        List<CelestialBody> moons = simulation.getChildren(simulation.getReferenceBody(ship));
        if (!moons.isEmpty()) {
            CelestialBody moon = moons.get(0);
            gc.setFill(Color.rgb(255, 170, 60));
            gc.fillText(String.format("Closest to %s: %,.0f km in %s", moon.getName(), prediction.getClosestApproach(moon) / 1000.0,
                    Format.duration(prediction.getClosestApproachTime(moon))), x, y + 22);
        }
    }

    private String formatApsis(double radius, CelestialBody reference) {
        if (Double.isInfinite(radius)) {
            return "escape";
        }
        return String.format("%,.1f km", (radius - reference.getRadius()) / 1000.0);
    }

    // ---------- keys ----------

    private void handleKeyReleased(KeyEvent event) {
        heldKeys.remove(event.getCode());
    }

    private void handleKeyPressed(KeyEvent event) {
        if (searchMode != SearchMode.NONE) {
            // typing goes to the search bar
            return;
        }
        heldKeys.add(event.getCode());
        switch (event.getCode()) {
            case SLASH:
            case DIVIDE:
                openSearch(SearchMode.FOCUS);
                break;
            case T:
                if (focusedShip() == null) {
                    flash("Focus on a ship to plan a transfer (press / to search)");
                } else if (simulation.hasCrashed(focusedShip())) {
                    flash(focusedShip().getName() + " has crashed");
                } else {
                    openSearch(SearchMode.TRANSFER);
                }
                break;
            case ESCAPE:
                transferQuery = null;
                transferShip = null;
                break;
            case SPACE:
                if (simulation.isRunning()) {
                    simulation.pause();
                } else {
                    simulation.start();
                }
                break;
            case DIGIT1:
            case NUMPAD1:
                launchShip(1);
                break;
            case DIGIT2:
            case NUMPAD2:
                launchShip(2);
                break;
            case DIGIT3:
            case NUMPAD3:
                launchShip(3);
                break;
            case DIGIT4:
            case NUMPAD4:
                launchShip(4);
                break;
            case DIGIT5:
            case NUMPAD5:
                launchShip(5);
                break;
            case G:
                go();
                break;
            case N:
                setFocus(Focus.next(simulation.getShips(), focus));
                break;
            case F:
                setFocus(Focus.next(Focus.targets(simulation), focus));
                break;
            case UP:
            case DOWN:
                if (autopilotWarp) {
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
                setFocus(focus);
                break;
            case P:
                showPrediction = !showPrediction;
                break;
            case V:
                renderer.getCamera().resetRotation();
                break;
            default:
                break;
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
