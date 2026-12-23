import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

/**
 * Autopilot class
 * Flies one ship on a whole trip on its own. Each ship can have its own autopilot.
 * There is one kind for each kind of trip:
 *
 *   AltitudeAutopilot   a new circular orbit around the same body (burn, coast half an orbit, burn)
 *   MoonAutopilot       a planet to one of its moons, or a moon back down to its planet
 *   SiblingAutopilot    one planet to another, or one moon of a planet to another
 *
 * Every trip goes through the same phases:
 *
 *   1. WAITING          wait for the departure point (launch window or escape angle)
 *   2. DEPARTURE_BURN   leave the current orbit
 *   3. COASTING         coast, with a few small course corrections (CourseCorrection)
 *   4. CAPTURE_BURN     slow down at closest approach into a round orbit
 *   5. DONE
 *
 * This class holds what they share: the burns, the capture, rounding off a
 * lopsided orbit, the time warp and step size, and the math log. It flies with
 * the same engine as the player (burn modes and full 10 m/s^2 thrust), only
 * throttling down on the very last physics step of a burn so the burn ends on
 * exactly the planned delta-v.
 *
 * A course correction search can take a good fraction of a second. Given an
 * executor (searchInBackground), the autopilot runs it there on a copy of the
 * simulation and reports isThinking() until it is done; the caller should hold
 * simulation time still meanwhile, so the burn happens at the moment it was
 * worked out for. Without one, the search runs straight away.
 *
 * The autopilot also suggests a time warp so that each part of the trip takes a
 * set number of real seconds, and the whole trip plays out in about a minute.
 * Call beforeStep() before every Simulation.update().
 * @author Ethan Kazenske
 * @version 2.0
 * @since 2026-12-10
 */

public abstract class Autopilot {
    public enum Mission { TO_MOON, TO_PLANET, CHANGE_ALTITUDE, TO_SIBLING }

    public enum Phase { WAITING, DEPARTURE_BURN, COASTING, CORRECTION_BURN, CAPTURE_BURN, DONE, CANCELLED, ABORTED }

    public static final double BURN_TIME_STEP = 0.1;
    public static final double MAX_TRIP_TIME = 12 * 86400.0;
    // corrections smaller than this are not worth a burn
    private static final double MIN_CORRECTION = 0.05;
    // eccentricity left after a capture that is fine as it is
    private static final double ROUND_ENOUGH = 0.01;
    private static final double MOON_STEPS_PER_ORBIT = 5000;
    private static final int MATH_LOG_EVENTS = 4;
    // an orbit has to stay well inside the sphere of influence, or the parent's pull takes it away
    static final double ORBIT_SPHERE_FRACTION = 0.75;

    // real seconds each part of the trip should take on screen
    private static final double WAIT_SECONDS = 7;
    private static final double DEPARTURE_SECONDS = 4;
    private static final double COAST_SECONDS = 33;
    private static final double CORRECTION_SECONDS = 1;
    private static final double CAPTURE_SECONDS = 4;

    private final Mission mission;
    protected final Simulation simulation;
    protected final Spacecraft ship;
    protected final CelestialBody destination;
    protected final double targetRadius;
    // which way round the destination to arrive: +1 counterclockwise, -1 clockwise, 0 not picked yet
    protected double targetSide;
    private final double startTime;
    private final double maxTripTime;

    private Phase phase = Phase.WAITING;
    protected String status = "";
    // simulation time left in the current part of the trip, for the time warp
    protected double remainingSimTime = 0;
    // time until the next thing that has to happen on the dot (a burn); infinity while cruising
    protected double nextEventIn = Double.POSITIVE_INFINITY;
    private double phaseRealSeconds = 0;
    private double coastRealSeconds = 0;

    // current burn: the delta-v to burn exactly, and the most a burn may use
    protected double burnTarget = 0;
    protected double burnCap = Double.POSITIVE_INFINITY;
    private double lastEccentricity = Double.POSITIVE_INFINITY;

    protected int correctionsDone = 0;
    protected double expectedCaptureTime = Double.NaN;
    // the last countdown to a burn point, to notice when it wraps round (the point just went by)
    protected double previousStartIn = Double.NaN;
    // after a capture that left the orbit lopsided: rounding it off
    private boolean roundingOff = false;
    // where to round it off: apoapsis (burn prograde) or periapsis (burn retrograde)
    private boolean roundOffAtApoapsis = true;

    // course correction searches: where to run them (null = straight away), and the one running
    private Executor searches;
    private CompletableFuture<CourseCorrection.Result> pendingCorrection;

    // the math panel: the most recent calculations, newest first
    private final List<List<String>> mathLog = new ArrayList<>();

    protected Autopilot(Mission mission, Simulation simulation, Spacecraft ship, CelestialBody destination,
            double targetRadius, double targetSide, double maxTripTime) {
        this.mission = mission;
        this.simulation = simulation;
        this.ship = ship;
        this.destination = destination;
        this.targetRadius = targetRadius;
        this.targetSide = targetSide;
        this.startTime = simulation.getSimulationTime();
        this.maxTripTime = maxTripTime;
        ship.setThrottle(1.0);
        status = label() + "planning";
    }

    // ---------- starting a trip ----------

    /**
     * The moon a mission would use if none is named. Going to a moon: the first
     * moon of the body the ship orbits. Going back: the moon the ship orbits.
     * Failing that, any moon, so whyCannotStart can say where the ship needs to be.
     * @return the moon, or null if the simulation has none
     */
    public static CelestialBody defaultMoon(Mission mission, Simulation simulation, Spacecraft ship) {
        return MoonAutopilot.chooseMoon(mission, simulation, ship);
    }

    /**
     * Whether the first ship can fly the mission with the default moon.
     */
    public static String whyCannotStart(Mission mission, Simulation simulation) {
        if (mission == null || simulation == null) {
            throw new IllegalArgumentException("Mission and simulation cannot be null");
        }
        Spacecraft ship = simulation.getShip();
        return whyCannotStart(mission, simulation, ship, defaultMoon(mission, simulation, ship));
    }

    /**
     * @param moon the moon to fly to (TO_MOON) or to leave (TO_PLANET); its parent is the planet
     * @return null if the mission can start now, otherwise the reason it can't
     */
    public static String whyCannotStart(Mission mission, Simulation simulation, Spacecraft ship, CelestialBody moon) {
        return MoonAutopilot.whyCannotGo(mission, simulation, ship, moon);
    }

    /**
     * Starts the mission for the first ship with the default moon.
     */
    public static Autopilot start(Mission mission, Simulation simulation) {
        if (mission == null || simulation == null) {
            throw new IllegalArgumentException("Mission and simulation cannot be null");
        }
        Spacecraft ship = simulation.getShip();
        return start(mission, simulation, ship, defaultMoon(mission, simulation, ship));
    }

    /**
     * Starts a trip between a planet and one of its moons.
     */
    public static Autopilot start(Mission mission, Simulation simulation, Spacecraft ship, CelestialBody moon) {
        if (mission == Mission.CHANGE_ALTITUDE) {
            throw new IllegalArgumentException("Use fly with an altitude plan to change altitude");
        }
        String reason = whyCannotStart(mission, simulation, ship, moon);
        if (reason != null) {
            throw new IllegalStateException(reason);
        }
        return new MoonAutopilot(mission, simulation, ship, moon);
    }

    /**
     * Whether the autopilot can fly a transfer planned with TransferPlanner (the T search).
     * @return null if it can, otherwise the reason it can't
     */
    public static String whyCannotFly(TransferPlanner.Plan plan, Simulation simulation, Spacecraft ship) {
        if (plan == null || simulation == null || ship == null) {
            throw new IllegalArgumentException("Plan, simulation and ship cannot be null");
        }
        switch (plan.getKind()) {
            case ALTITUDE:
                return AltitudeAutopilot.whyCannotFly(simulation, ship, plan.getFrom());
            case TO_MOON:
                String tooSmall = whyCannotOrbit(simulation, plan.getTarget());
                return tooSmall != null ? tooSmall : whyCannotStart(Mission.TO_MOON, simulation, ship, plan.getTarget());
            case TO_PARENT:
                return whyCannotStart(Mission.TO_PLANET, simulation, ship, plan.getFrom());
            default:
                return SiblingAutopilot.whyCannotFly(simulation, ship, plan.getFrom(), plan.getTarget());
        }
    }

    /**
     * A body can only be orbited if the capture orbit fits inside its sphere of
     * influence. Phobos's gravity only beats Mars's out to about 7 km from its
     * center, which is inside Phobos itself.
     * @return null if it can be orbited, otherwise why not
     */
    public static String whyCannotOrbit(Simulation simulation, CelestialBody body) {
        double sphere = simulation.sphereOfInfluenceRadius(body);
        if (body.getRadius() + TransferPlanner.captureAltitude(body) < ORBIT_SPHERE_FRACTION * sphere) {
            return null;
        }
        return String.format("%s is too small to orbit: its gravity only beats %s's out to %,.0f km from its center",
                body.getName(), simulation.getParent(body).getName(), sphere / 1000);
    }

    /**
     * Starts flying a transfer planned with TransferPlanner (the T search).
     */
    public static Autopilot fly(TransferPlanner.Plan plan, Simulation simulation, Spacecraft ship) {
        String reason = whyCannotFly(plan, simulation, ship);
        if (reason != null) {
            throw new IllegalStateException(reason);
        }
        switch (plan.getKind()) {
            case ALTITUDE:
                return new AltitudeAutopilot(simulation, ship, plan.getFrom(), plan.getTargetAltitude());
            case TO_MOON:
                return new MoonAutopilot(Mission.TO_MOON, simulation, ship, plan.getTarget());
            case TO_PARENT:
                return new MoonAutopilot(Mission.TO_PLANET, simulation, ship, plan.getFrom());
            default:
                return new SiblingAutopilot(simulation, ship, plan.getFrom(), plan.getTarget(),
                        InterplanetaryTransfer.findWindow(simulation, plan.getFrom(), plan.getTarget()));
        }
    }

    // ---------- each step ----------

    /**
     * Decides what the engine does for the next physics step.
     */
    public void beforeStep() {
        if (!isActive()) {
            return;
        }
        if (pendingCorrection != null && !finishCorrectionSearch()) {
            return;
        }
        nextEventIn = Double.POSITIVE_INFINITY;
        if (simulation.hasCrashed(ship)) {
            abort("crashed into " + simulation.getCrashedInto(ship).getName());
            return;
        }
        if (simulation.getSimulationTime() - startTime > maxTripTime) {
            abort("missed " + destination.getName());
            return;
        }
        switch (phase) {
            case WAITING:
                waitToDepart();
                break;
            case DEPARTURE_BURN:
                continueDeparture();
                break;
            case COASTING:
                if (roundingOff) {
                    coastToApsis(roundOffAtApoapsis);
                } else {
                    coast();
                }
                break;
            case CORRECTION_BURN:
                continueExactBurn(Phase.COASTING);
                break;
            case CAPTURE_BURN:
                continueCaptureBurn();
                break;
            default:
                break;
        }
    }

    /** 1. Waits for the departure point, and starts the departure burn there. */
    protected abstract void waitToDepart();

    /** 2. Keeps the departure burn going, and starts coasting once it is done. */
    protected abstract void continueDeparture();

    /** 3. Coasts to the destination, with course corrections, until the capture burn starts. */
    protected abstract void coast();

    /** Called once the departure burn is over and the coast begins. */
    protected void onCoastStart() {
    }

    protected final void startCoast() {
        phase = Phase.COASTING;
        phaseRealSeconds = 0;
        previousStartIn = Double.NaN;
        onCoastStart();
    }

    // ---------- shared departure ----------

    /**
     * Leaving a body: escape on a hyperbola whose outgoing direction points the
     * given way. Leaving a moon that is backwards along the moon's path, so the
     * ship is left slower than the moon and falls toward the planet. On a
     * hyperbola the outgoing direction is nu_inf = acos(-1 / e) past periapsis,
     * so the burn happens nu_inf before it. The escape stays in the plane of
     * the parking orbit, so the direction is laid flat onto that plane; any tilt
     * left over is taken out by the course corrections.
     * @param direction which way to be heading once free of the body
     * @param vInf speed relative to the body once free of it
     * @param waiting what the status line says while counting down
     */
    protected void waitForEscapePoint(CelestialBody body, Vector3D direction, double vInf, String waiting) {
        double bodyMu = Constants.GRAVITATIONAL_CONSTANT * body.getMass();
        Vector3D r = ship.getPosition().subtract(body.getPosition());
        Vector3D v = ship.getVelocity().subtract(body.getVelocity());
        // angles are measured round the parking orbit's normal, the way the ship goes
        Vector3D normal = r.cross(v).normalize();
        Vector3D flatDirection = direction.projectOntoPlane(normal).normalize();
        double escapeSpeed = Math.sqrt(vInf * vInf + 2 * bodyMu / r.magnitude());
        double deltaV = escapeSpeed - v.magnitude();
        double eccentricity = 1 + r.magnitude() * vInf * vInf / bodyMu;
        double asymptoteAngle = Math.acos(-1.0 / eccentricity);

        Vector3D burnPoint = flatDirection.rotateAbout(normal, -asymptoteAngle);
        double angleToGo = Math.atan2(r.cross(burnPoint).dot(normal), r.dot(burnPoint));
        if (angleToGo < 0) {
            angleToGo += 2 * Math.PI;
        }
        double angularRate = r.cross(v).magnitude() / r.magnitudeSquared();
        double startIn = angleToGo / angularRate - Spacecraft.burnDuration(deltaV) / 2;
        remainingSimTime = Math.max(0, startIn);
        nextEventIn = remainingSimTime;
        status = label() + waiting + ", burn in " + formatDuration(startIn);
        // start once the countdown reaches zero, or if it wrapped round (the point just went by)
        boolean wrapped = !Double.isNaN(previousStartIn) && startIn > previousStartIn + 60;
        previousStartIn = startIn;
        if (startIn <= 0 || wrapped) {
            burnTarget = deltaV;
            beginBurn(Phase.DEPARTURE_BURN, BurnMode.PROGRADE);
            continueExactBurn(null);
            logMath("Escape from " + body.getName(),
                    String.format("v∞ = %s m/s, r = %s km, μ = %s", MathSheet.num(vInf), MathSheet.km(r.magnitude()),
                            MathSheet.num(bodyMu)),
                    String.format("hyperbola e = 1 + r v∞² / μ = %s", MathSheet.num(eccentricity)),
                    String.format("leaves at ν∞ = acos(−1/e) = %.1f° past the burn", Math.toDegrees(asymptoteAngle)),
                    String.format("Δv = √(v∞² + 2μ/r) − v = %s − %s = %s m/s", MathSheet.num(escapeSpeed),
                            MathSheet.num(v.magnitude()), MathSheet.num(deltaV)),
                    String.format("burn %s s, starting half of it before the point",
                            MathSheet.num(Spacecraft.burnDuration(deltaV))));
        }
    }

    /**
     * Keeps an exact departure burn going, and starts coasting once it is done.
     * @param burning what the status line calls the burn
     */
    protected void continueExactDeparture(String burning) {
        continueExactBurn(null);
        if (phase == Phase.DEPARTURE_BURN) {
            status = label() + String.format("%s, %,.0f / %,.0f m/s", burning, ship.getBurnDeltaV(), burnTarget);
        } else {
            startCoast();
        }
    }

    // ---------- course corrections ----------

    /**
     * The plane the trip should arrive in, as its normal: course corrections aim
     * to pass the destination in this plane. By default the plane of the
     * destination's own orbit (Mars's orbit round the Sun on the way to Mars).
     */
    protected Vector3D tripNormal() {
        CelestialBody parent = simulation.getParent(destination);
        return parent == null ? Vector3D.UNIT_Z : OrbitalElements.orbitNormal(destination, parent);
    }

    /**
     * Works out a course correction and starts the burn. Without an executor
     * that happens now; with one, the search runs there, and the burn starts
     * once it is done (meanwhile isThinking() is true).
     * @return true if a burn started or a search is running: the caller has nothing more to do this step
     */
    protected boolean correct(CourseCorrection search) {
        if (searches == null) {
            return applyCorrection(search.solve());
        }
        pendingCorrection = CompletableFuture.supplyAsync(search::solve, searches);
        remainingSimTime = 0;
        status = label() + "working out course correction " + correctionsDone;
        return true;
    }

    /**
     * @return true if the search is done (and its answer used), false if it is still running
     */
    private boolean finishCorrectionSearch() {
        if (!pendingCorrection.isDone()) {
            return false;
        }
        CourseCorrection.Result result;
        try {
            result = pendingCorrection.join();
        } catch (CompletionException e) {
            pendingCorrection = null;
            Throwable cause = e.getCause() == null ? e : e.getCause();
            abort("course correction failed (" + cause.getMessage() + ")");
            return false;
        }
        pendingCorrection = null;
        // if the answer was to burn, this step is taken care of
        return !applyCorrection(result);
    }

    /**
     * @return true if the correction is big enough to burn, and the burn has started
     */
    private boolean applyCorrection(CourseCorrection.Result result) {
        targetSide = result.targetSide();
        if (!Double.isNaN(result.approachTime())) {
            expectedCaptureTime = result.approachTime();
        }
        String mode = modeName(result.mode());
        String normalMode = modeName(result.normalMode());
        logMath(String.format("Course correction %d (%s)", correctionsDone,
                        result.onForecast() ? "predicted on the forecast" : "predicted with full gravity"),
                String.format("aim on the B-plane: B_T = %sb, B_R = 0, b = r_p √(1 + 2μ / (r_p v∞²)), r_p = %s km",
                        targetSide >= 0 ? "" : "−", MathSheet.km(targetRadius)),
                "B_T alone by bisection, then B_T and B_R together by Newton's method",
                String.format("%d predicted paths: burn %s m/s %s, %s m/s %s", result.paths(),
                        MathSheet.num(Math.abs(result.deltaV())), mode, MathSheet.num(Math.abs(result.normalDeltaV())),
                        normalMode),
                String.format("predicted pass: %s km (%s km off the plane), %s from now",
                        MathSheet.km(result.predictedMiss()), MathSheet.km(Math.abs(result.predictedHeight())),
                        formatDuration(expectedCaptureTime - simulation.getSimulationTime())));
        // one burn along the sum of the two, with the ship pointed once and held there, so the burn
        // matches the instant velocity change the search predicted (a burn that kept turning to stay
        // "normal" would swing the velocity round instead of adding to it)
        CelestialBody reference = simulation.getReferenceBody(ship);
        Vector3D deltaV = Spacecraft.burnDirection(result.axis(), ship, reference).scale(result.deltaV())
                .add(Spacecraft.burnDirection(BurnMode.NORMAL, ship, reference).scale(result.normalDeltaV()));
        if (deltaV.magnitude() < MIN_CORRECTION) {
            return false;
        }
        burnTarget = deltaV.magnitude();
        beginBurn(Phase.CORRECTION_BURN, BurnMode.FIXED);
        ship.setHeading(deltaV);
        continueExactBurn(Phase.COASTING);
        status = label() + String.format("course correction, %.2f m/s %s and %.2f m/s %s",
                Math.abs(result.deltaV()), mode, Math.abs(result.normalDeltaV()), normalMode);
        return true;
    }

    private static String modeName(BurnMode mode) {
        return mode.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /**
     * Runs course correction searches on this executor from now on, instead of straight away.
     */
    public void searchInBackground(Executor executor) {
        this.searches = executor;
    }

    /**
     * @return true while a course correction search is running elsewhere; hold simulation time still until it is done
     */
    public boolean isThinking() {
        return pendingCorrection != null;
    }

    // ---------- 4. capture ----------

    /**
     * Once inside the destination's sphere of influence: count down to closest
     * approach, and start the capture burn half a burn before it.
     * @return true if the ship is inside it
     */
    protected boolean approachForCapture() {
        if (simulation.getReferenceBody(ship) != destination) {
            return false;
        }
        OrbitalElements orbit = OrbitalElements.of(ship, destination);
        double periapsisSpeed = Math.sqrt(orbit.getMu() * (2 / orbit.getPeriapsis() - 1 / orbit.getSemiMajorAxis()));
        double captureDeltaV = periapsisSpeed - Math.sqrt(orbit.getMu() / orbit.getPeriapsis());
        double startIn = orbit.getTimeToPeriapsis() - Spacecraft.burnDuration(captureDeltaV) / 2;
        remainingSimTime = Math.max(0, startIn);
        nextEventIn = remainingSimTime;
        status = label() + "approaching " + destination.getName() + ", capture in " + formatDuration(startIn);
        if (startIn <= 0) {
            beginCapture(orbit.getPeriapsis(), periapsisSpeed, captureDeltaV, orbit.getMu());
        }
        return true;
    }

    /**
     * Starts the capture burn: retrograde against the destination's motion,
     * until the orbit is as round as it gets.
     */
    protected void beginCapture(double radius, double periapsisSpeed, double captureDeltaV, double mu) {
        burnCap = captureDeltaV * 1.5;
        lastEccentricity = Double.POSITIVE_INFINITY;
        beginBurn(Phase.CAPTURE_BURN, BurnMode.RETROGRADE);
        ship.setBurnReference(destination);
        logMath("Capture at " + destination.getName(),
                String.format("closest pass r = %s km", MathSheet.km(radius)),
                String.format("v there = %s m/s, v_circ = √(μ/r) = %s m/s", MathSheet.num(periapsisSpeed),
                        MathSheet.num(Math.sqrt(mu / radius))),
                String.format("Δv = %s m/s retrograde, burn %s s", MathSheet.num(captureDeltaV),
                        MathSheet.num(Spacecraft.burnDuration(captureDeltaV))),
                "started half a burn early, stops when e stops falling");
    }

    private void continueCaptureBurn() {
        OrbitalElements orbit = OrbitalElements.of(ship, destination);
        double eccentricity = orbit.getEccentricity();
        remainingSimTime = Spacecraft.burnDuration(Math.max(0, burnCap / 1.5 - ship.getBurnDeltaV()));
        status = label() + String.format("%s burn, %,.0f m/s",
                mission == Mission.CHANGE_ALTITUDE || roundingOff ? "circularization" : "capture", ship.getBurnDeltaV());
        // keep burning until the orbit is as round as it gets (eccentricity stops falling)
        boolean roundest = orbit.isBound() && eccentricity > lastEccentricity;
        lastEccentricity = eccentricity;
        if (!roundest && eccentricity >= 0.0005 && ship.getBurnDeltaV() < burnCap) {
            return;
        }
        endBurn();
        if (!roundingOff && orbit.isBound() && eccentricity > ROUND_ENOUGH) {
            // a long capture burn around a fast flyby leaves the orbit lopsided (its low point can
            // even be underground). Round it off at periapsis (keeping the low point, close to the
            // target height) if that is safely above the ground, otherwise at apoapsis, which also
            // lifts the low point
            roundOffAtApoapsis = orbit.getPeriapsis()
                    < destination.getRadius() + 0.5 * TransferPlanner.captureAltitude(destination);
            roundingOff = true;
            phase = Phase.COASTING;
            phaseRealSeconds = 0;
            previousStartIn = Double.NaN;
            return;
        }
        phase = Phase.DONE;
        status = String.format("Arrived: orbiting %s at %,.0f km (%,.0f m/s used)", destination.getName(),
                (orbit.getSemiMajorAxis() - destination.getRadius()) / 1000, ship.getTotalDeltaV());
        logMath("Arrived",
                String.format("a = %s km (%s km up), e = %s", MathSheet.km(orbit.getSemiMajorAxis()),
                        MathSheet.km(orbit.getSemiMajorAxis() - destination.getRadius()), MathSheet.num(eccentricity)),
                String.format("total Δv = %s m/s", MathSheet.num(ship.getTotalDeltaV())));
    }

    /**
     * Coasts to apoapsis (to burn prograde) or periapsis (to burn retrograde),
     * then starts the burn that rounds off the orbit half a burn early. Used for
     * burn 2 of an altitude change (apoapsis when climbing, periapsis when
     * dropping), and to tidy up after a lopsided capture.
     */
    protected void coastToApsis(boolean atApoapsis) {
        OrbitalElements orbit = OrbitalElements.of(ship, destination);
        if (!orbit.isBound()) {
            abort("escaping " + destination.getName());
            return;
        }
        double period = orbit.getPeriod();
        double toPeriapsis = orbit.getTimeToPeriapsis();
        double toApsis = atApoapsis ? (toPeriapsis + period / 2) % period : toPeriapsis;
        double apsis = atApoapsis ? orbit.getApoapsis() : orbit.getPeriapsis();
        double speedThere = Math.sqrt(orbit.getMu() * (2 / apsis - 1 / orbit.getSemiMajorAxis()));
        double burn2 = Math.abs(Math.sqrt(orbit.getMu() / apsis) - speedThere);
        double startIn = toApsis - Spacecraft.burnDuration(burn2) / 2;
        remainingSimTime = Math.max(0, startIn);
        nextEventIn = remainingSimTime;
        status = label() + "coasting to " + (atApoapsis ? "apoapsis" : "periapsis") + ", burn in " + formatDuration(startIn);
        // start once the countdown reaches zero, or if it wrapped round (the point just went by)
        boolean wrapped = !Double.isNaN(previousStartIn) && startIn > previousStartIn + period / 4;
        previousStartIn = startIn;
        if (startIn <= 0 || wrapped) {
            burnCap = burn2 * 1.5 + 1;
            lastEccentricity = Double.POSITIVE_INFINITY;
            beginBurn(Phase.CAPTURE_BURN, atApoapsis ? BurnMode.PROGRADE : BurnMode.RETROGRADE);
            logMath((roundingOff ? "Rounding off at " : "Circularizing at ") + (atApoapsis ? "apoapsis" : "periapsis"),
                    String.format("r = %s km, a = %s km", MathSheet.km(apsis), MathSheet.km(orbit.getSemiMajorAxis())),
                    String.format("v = √(μ (2/r − 1/a)) = %s m/s", MathSheet.num(speedThere)),
                    String.format("v_circ = √(μ/r) = %s m/s", MathSheet.num(Math.sqrt(orbit.getMu() / apsis))),
                    String.format("Δv = %s m/s, until e stops falling", MathSheet.num(burn2)));
        }
    }

    // ---------- burns ----------

    protected void beginBurn(Phase burnPhase, BurnMode mode) {
        ship.setBurnMode(BurnMode.NONE);
        ship.setBurnMode(mode);
        ship.setThrottle(1.0);
        phase = burnPhase;
        phaseRealSeconds = 0;
    }

    /**
     * Burns until exactly burnTarget m/s is used, throttling the last step.
     * @param next phase after the burn, or null for COASTING
     */
    protected void continueExactBurn(Phase next) {
        double remaining = burnTarget - ship.getBurnDeltaV();
        remainingSimTime = Spacecraft.burnDuration(remaining);
        if (remaining <= 1e-9) {
            endBurn();
            phase = next != null ? next : Phase.COASTING;
            return;
        }
        double fullStep = Spacecraft.THRUST_ACCELERATION * simulation.getTimeStep();
        ship.setThrottle(Math.min(1.0, remaining / fullStep));
    }

    protected void endBurn() {
        ship.setBurnMode(BurnMode.NONE);
        ship.setThrottle(1.0);
        ship.setBurnReference(null);
    }

    // ---------- math log ----------

    /**
     * Records one calculation for the math panel; only the last few are kept.
     */
    protected void logMath(String title, String... lines) {
        List<String> entry = new ArrayList<>();
        entry.add(String.format("[%s] %s", Format.duration(simulation.getSimulationTime()), title));
        for (String line : lines) {
            entry.add("  " + line);
        }
        mathLog.add(0, entry);
        while (mathLog.size() > MATH_LOG_EVENTS) {
            mathLog.remove(mathLog.size() - 1);
        }
    }

    /**
     * @return the most recent calculations the autopilot made, newest first, for the math panel
     */
    public List<String> getMathLog() {
        List<String> lines = new ArrayList<>();
        for (List<String> entry : mathLog) {
            lines.addAll(entry);
        }
        return lines;
    }

    // ---------- control ----------

    public void cancel() {
        if (isActive()) {
            endBurn();
            pendingCorrection = null;
            phase = Phase.CANCELLED;
            status = label() + "cancelled";
        }
    }

    protected void abort(String reason) {
        endBurn();
        phase = Phase.ABORTED;
        status = label() + "aborted, " + reason;
    }

    /**
     * Counts real seconds, so the suggested warp can keep each part on schedule.
     * Time spent waiting for a correction search doesn't count.
     */
    public void frame(double realSeconds) {
        if (isThinking()) {
            return;
        }
        phaseRealSeconds += realSeconds;
        if (phase == Phase.COASTING) {
            coastRealSeconds += realSeconds;
        }
    }

    /**
     * Time warp that finishes the current part of the trip in its share of real time.
     */
    public double getSuggestedWarp() {
        double budgetLeft;
        switch (phase) {
            case WAITING:
                budgetLeft = WAIT_SECONDS - phaseRealSeconds;
                break;
            case DEPARTURE_BURN:
                budgetLeft = DEPARTURE_SECONDS - phaseRealSeconds;
                break;
            case COASTING:
                budgetLeft = COAST_SECONDS - coastRealSeconds;
                break;
            case CORRECTION_BURN:
                budgetLeft = CORRECTION_SECONDS - phaseRealSeconds;
                break;
            case CAPTURE_BURN:
                budgetLeft = CAPTURE_SECONDS - phaseRealSeconds;
                break;
            default:
                return TimeWarp.MIN_WARP;
        }
        double warp = remainingSimTime / Math.max(0.5, budgetLeft);
        return Math.max(TimeWarp.MIN_WARP, Math.min(TimeWarp.MAX_WARP, Math.round(warp)));
    }

    /**
     * Burns need short steps to end accurately; coasting can use any step.
     */
    public double getMaxTimeStep() {
        boolean burning = phase == Phase.DEPARTURE_BURN || phase == Phase.CORRECTION_BURN || phase == Phase.CAPTURE_BURN;
        if (burning) {
            return BURN_TIME_STEP;
        }
        if (!isActive()) {
            return Double.POSITIVE_INFINITY;
        }
        // don't step past the moment the next burn is due
        double step = Math.max(BURN_TIME_STEP, nextEventIn / 10);
        CelestialBody around = simulation.getParent(destination);
        if (mission != Mission.CHANGE_ALTITUDE && around != null && around != simulation.getCentralBody()) {
            // flying to a moon: step the moons finely enough to know where it will be to within a km
            // (Enceladus goes round Saturn in 33 hours; at 300 s steps it drifts 70 km in a day)
            Vector3D r = destination.getPosition().subtract(around.getPosition());
            double mu = Constants.GRAVITATIONAL_CONSTANT * (around.getMass() + destination.getMass());
            double period = 2 * Math.PI * Math.sqrt(Math.pow(r.magnitude(), 3) / mu);
            step = Math.min(step, Math.max(BURN_TIME_STEP, period / MOON_STEPS_PER_ORBIT));
        }
        return step;
    }

    // ---------- state ----------

    public boolean isActive() {
        return phase != Phase.DONE && phase != Phase.CANCELLED && phase != Phase.ABORTED;
    }

    public Phase getPhase() {
        return phase;
    }

    public Mission getMission() {
        return mission;
    }

    public Spacecraft getShip() {
        return ship;
    }

    public CelestialBody getDestination() {
        return destination;
    }

    public String getStatus() {
        return status;
    }

    public int getCorrectionsDone() {
        return correctionsDone;
    }

    /**
     * @return what the status line starts with, such as "To Mars: "
     */
    protected String label() {
        return "To " + destination.getName() + ": ";
    }

    protected static String formatDuration(double seconds) {
        if (Double.isInfinite(seconds)) {
            return "never";
        }
        long s = Math.max(0, (long) seconds);
        long days = s / 86400;
        long hours = (s % 86400) / 3600;
        long minutes = (s % 3600) / 60;
        return days > 0 ? String.format("%dd %dh %02dm", days, hours, minutes)
                : String.format("%dh %02dm %02ds", hours, minutes, s % 60);
    }
}
