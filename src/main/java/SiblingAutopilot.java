/**
 * SiblingAutopilot class
 * Flies between two bodies that orbit the same parent: one planet to another
 * (Earth to Mars) or one moon of a planet to another (Io to Europa).
 *
 * The launch window comes from InterplanetaryTransfer. The ship escapes its
 * parking orbit forwards or backwards along the body's path, then makes three
 * corrections: once free of the body and halfway there (both predicted on the
 * forecast, which is fast for trips of years), and a last one shortly before
 * arriving (predicted with full gravity).
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */

final class SiblingAutopilot extends Autopilot {
    // the last correction: this long before arriving, or a fifth of the
    // trip if that is shorter (a moon-to-moon trip takes about a day)
    private static final double FINAL_CORRECTION_TIME = 4 * 86400.0;
    private static final double FINAL_CORRECTION_FRACTION = 0.2;
    // extra time allowed past twice the transfer before giving up
    private static final double SPARE_TIME = 60 * 86400.0;

    private final CelestialBody origin;
    private final InterplanetaryTransfer.Window window;
    private double departedAt = Double.NaN;
    private boolean windowLogged = false;

    /**
     * Which way round the target to arrive is picked at the first correction (whichever is closer).
     */
    SiblingAutopilot(Simulation simulation, Spacecraft ship, CelestialBody from, CelestialBody target,
            InterplanetaryTransfer.Window window) {
        super(Mission.TO_SIBLING, simulation, ship, target, target.getRadius() + TransferPlanner.captureAltitude(target),
                0, Math.max(0, window.departureTime() - simulation.getSimulationTime()) + 2 * window.transferTime()
                        + SPARE_TIME);
        this.origin = from;
        this.window = window;
    }

    /**
     * @return null if the ship can fly from one body to the other now, otherwise why not
     */
    static String whyCannotFly(Simulation simulation, Spacecraft ship, CelestialBody from, CelestialBody target) {
        if (!InterplanetaryTransfer.handles(simulation, from, target)) {
            return "The autopilot can't fly " + from.getName() + " to " + target.getName();
        }
        String tooSmall = whyCannotOrbit(simulation, target);
        if (tooSmall != null) {
            return tooSmall;
        }
        if (simulation.hasCrashed(ship)) {
            return "The ship has crashed";
        }
        if (simulation.getReferenceBody(ship) != from) {
            return "Must be orbiting " + from.getName();
        }
        OrbitalElements orbit = OrbitalElements.of(ship, from);
        if (!orbit.isBound() || orbit.getApoapsis() > ORBIT_SPHERE_FRACTION * simulation.sphereOfInfluenceRadius(from)) {
            return "Must be in a closer orbit around " + from.getName();
        }
        if (InterplanetaryTransfer.findWindow(simulation, from, target) == null) {
            return "No launch window to " + target.getName() + " in the next 250 years";
        }
        return null;
    }

    // ---------- 1. waiting ----------

    /**
     * Counts down to the window, then (half a parking orbit before it) waits for
     * the point to escape from: forwards along the body's path to go out to a
     * farther one, backwards to go in.
     */
    @Override
    protected void waitToDepart() {
        OrbitalElements parking = OrbitalElements.of(ship, origin);
        double toWindow = window.departureTime() - simulation.getSimulationTime();
        if (!windowLogged) {
            windowLogged = true;
            logMath("Launch window to " + destination.getName(),
                    String.format("%s must lead by %.1f° (now %.1f°)", destination.getName(),
                            Math.toDegrees(window.requiredPhase()), Math.toDegrees(window.currentPhase())),
                    "window in " + formatDuration(toWindow) + ", trip " + formatDuration(window.transferTime()),
                    String.format("leave at v∞ = %s m/s %s along %s's path", MathSheet.num(window.vInfinityOut()),
                            window.outward() ? "forwards" : "backwards", origin.getName()),
                    String.format("start lining up half a parking orbit early (T/2 = %s)",
                            formatDuration(parking.getPeriod() / 2)));
        }
        double untilEscapeWait = toWindow - parking.getPeriod() / 2;
        if (untilEscapeWait > 0) {
            remainingSimTime = toWindow;
            nextEventIn = untilEscapeWait;
            status = label() + "waiting for launch window, burn in " + formatDuration(toWindow);
            return;
        }
        CelestialBody parent = simulation.getParent(origin);
        Vector3D along = origin.getVelocity().subtract(parent.getVelocity()).normalize();
        waitForEscapePoint(origin, window.outward() ? along : along.negate(), window.vInfinityOut(), "lining up to escape");
    }

    // ---------- 2. departure ----------

    @Override
    protected void continueDeparture() {
        continueExactDeparture("escape burn");
    }

    // ---------- 3. coasting ----------

    @Override
    protected void onCoastStart() {
        departedAt = simulation.getSimulationTime();
        expectedCaptureTime = departedAt + window.transferTime();
    }

    /**
     * Corrects once free of the body, again halfway, and a last time a few days
     * out; then captures like any other trip.
     */
    @Override
    protected void coast() {
        double now = simulation.getSimulationTime();
        CelestialBody reference = simulation.getReferenceBody(ship);
        double toGo = ship.getPosition().distanceTo(destination.getPosition());
        double closingSpeed = ship.getVelocity().subtract(destination.getVelocity()).magnitude();
        boolean firstDue = correctionsDone == 0 && reference == simulation.getParent(origin);
        boolean secondDue = correctionsDone == 1 && now > departedAt + 0.5 * (expectedCaptureTime - departedAt);
        double finalTime = Math.min(FINAL_CORRECTION_TIME, FINAL_CORRECTION_FRACTION * window.transferTime());
        boolean finalDue = correctionsDone == 2 && toGo < finalTime * closingSpeed;
        if (firstDue || secondDue || finalDue) {
            correctionsDone++;
            // far away the forecast is fast and good enough; the last one needs full gravity
            CelestialBody forecastCenter = finalDue ? null : simulation.getParent(origin);
            if (correct(CourseCorrection.forSiblingTrip(simulation, ship, destination, targetRadius, targetSide,
                    tripNormal(), expectedCaptureTime, correctionsDone >= 2, forecastCenter, window.transferTime()))) {
                return;
            }
        }
        if (correctionsDone >= 3 && reference != destination && startCaptureEarly(now, closingSpeed)) {
            return;
        }
        if (approachForCapture()) {
            return;
        }
        remainingSimTime = Math.max(0, expectedCaptureTime - now);
        // near the end keep steps short enough not to fly straight through a small
        // sphere of influence between two looks (Enceladus's is under 500 km)
        double sphere = simulation.sphereOfInfluenceRadius(destination);
        nextEventIn = Math.max(remainingSimTime, 5 * sphere / Math.max(1, closingSpeed));
        status = label() + "coasting to " + destination.getName() + ", arrive in " + formatDuration(remainingSimTime);
    }

    /**
     * A small moon's sphere of influence can be crossed in less time than the
     * capture burn takes (Enceladus's in about a minute, against a burn of three),
     * so once the last correction has fixed the arrival time, the capture can
     * start before the ship gets there, measured against the moon's motion.
     * @return true if the burn started
     */
    private boolean startCaptureEarly(double now, double closingSpeed) {
        double mu = Constants.GRAVITATIONAL_CONSTANT * destination.getMass();
        double periapsisSpeed = Math.sqrt(closingSpeed * closingSpeed + 2 * mu / targetRadius);
        double captureDeltaV = periapsisSpeed - Math.sqrt(mu / targetRadius);
        double startIn = expectedCaptureTime - now - Spacecraft.burnDuration(captureDeltaV) / 2;
        if (startIn > 0) {
            nextEventIn = Math.min(nextEventIn, startIn);
            return false;
        }
        beginCapture(targetRadius, periapsisSpeed, captureDeltaV, mu);
        status = label() + "capture burn starting before reaching " + destination.getName();
        return true;
    }
}
