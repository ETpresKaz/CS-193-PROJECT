/**
 * Autopilot class
 * Flies a whole Earth-to-Moon or Moon-to-Earth trip on its own:
 *
 *   1. WAITING          wait for the departure point (launch window or escape angle)
 *   2. DEPARTURE_BURN   leave the current orbit
 *   3. COASTING         coast, with up to two small course corrections
 *   4. CAPTURE_BURN     slow down at closest approach into a round orbit
 *   5. DONE
 *
 * It flies with the same engine as the player (burn modes and full 10 m/s^2
 * thrust), only throttling down on the very last physics step of a burn so the
 * burn ends on exactly the planned delta-v.
 *
 * Course corrections are found by "shooting": the trajectory predictor is run
 * with different small prograde/retrograde burns, and bisection finds the burn
 * whose predicted closest approach is the target altitude.
 *
 * The autopilot also suggests a time warp so that each part of the trip takes a
 * set number of real seconds, and the whole trip plays out in about a minute.
 * Call beforeStep() before every Simulation.update().
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */

public final class Autopilot {
    public enum Mission { TO_MOON, TO_EARTH }

    public enum Phase { WAITING, DEPARTURE_BURN, COASTING, CORRECTION_BURN, CAPTURE_BURN, DONE, CANCELLED, ABORTED }

    public static final double LUNAR_ORBIT_ALTITUDE = 100_000;
    public static final double EARTH_ORBIT_ALTITUDE = 400_000;
    public static final double BURN_TIME_STEP = 0.1;
    public static final double MAX_TRIP_TIME = 12 * 86400.0;
    private static final double MIN_CORRECTION = 0.05;
    private static final double MAX_CORRECTION = 300.0;
    private static final double AIM_TOLERANCE = 5_000;
    private static final double MAX_WARP = TimeWarp.MAX_WARP;

    // real seconds each part of the trip should take on screen
    private static final double WAIT_SECONDS = 7;
    private static final double DEPARTURE_SECONDS = 4;
    private static final double COAST_SECONDS = 33;
    private static final double CORRECTION_SECONDS = 1;
    private static final double CAPTURE_SECONDS = 4;

    private final Mission mission;
    private final Simulation simulation;
    private final Spacecraft ship;
    private final CelestialBody earth;
    private final CelestialBody moon;
    private final CelestialBody destination;
    private final double targetRadius;
    private final double targetSide;
    private final double startTime;

    private Phase phase = Phase.WAITING;
    private String status = "";
    private double remainingSimTime = 0;
    private double phaseRealSeconds = 0;
    private double coastRealSeconds = 0;

    // current burn
    private double burnTarget = 0;
    private double burnCap = Double.POSITIVE_INFINITY;
    private double lastEccentricity = Double.POSITIVE_INFINITY;

    // coasting
    private int correctionsDone = 0;
    private double expectedCaptureTime = Double.NaN;
    private double previousStartIn = Double.NaN;

    private Autopilot(Mission mission, Simulation simulation) {
        this.mission = mission;
        this.simulation = simulation;
        this.ship = simulation.getShip();
        this.earth = simulation.getEarth();
        this.moon = simulation.getCelestialBodies().get(1);
        this.destination = mission == Mission.TO_MOON ? moon : earth;
        this.targetRadius = destination.getRadius()
                + (mission == Mission.TO_MOON ? LUNAR_ORBIT_ALTITUDE : EARTH_ORBIT_ALTITUDE);
        // arrive going the same way round as the Moon goes round Earth
        Vector2D moonR = moon.getPosition().subtract(earth.getPosition());
        Vector2D moonV = moon.getVelocity().subtract(earth.getVelocity());
        this.targetSide = moonR.cross(moonV) >= 0 ? 1.0 : -1.0;
        this.startTime = simulation.getSimulationTime();
        ship.setThrottle(1.0);
        status = label() + "planning";
    }

    /**
     * @return null if the mission can start now, otherwise the reason it can't
     */
    public static String whyCannotStart(Mission mission, Simulation simulation) {
        if (mission == null || simulation == null) {
            throw new IllegalArgumentException("Mission and simulation cannot be null");
        }
        if (simulation.getCelestialBodies().size() < 2) {
            return "No Moon in this scenario (try 4 or 5)";
        }
        if (simulation.hasCrashed()) {
            return "The ship has crashed";
        }
        CelestialBody earth = simulation.getEarth();
        CelestialBody moon = simulation.getCelestialBodies().get(1);
        Spacecraft ship = simulation.getShip();
        if (mission == Mission.TO_MOON) {
            if (simulation.getReferenceBody() != earth) {
                return "Must be orbiting Earth";
            }
            OrbitalElements orbit = OrbitalElements.of(ship, earth);
            double moonDistance = moon.getPosition().distanceTo(earth.getPosition());
            if (!orbit.isBound() || orbit.getApoapsis() > moonDistance / 2) {
                return "Must be in a low Earth orbit";
            }
        } else {
            if (simulation.getReferenceBody() != moon) {
                return "Must be orbiting the Moon";
            }
            if (!OrbitalElements.of(ship, moon).isBound()) {
                return "Must be in orbit around the Moon";
            }
        }
        return null;
    }

    public static Autopilot start(Mission mission, Simulation simulation) {
        String reason = whyCannotStart(mission, simulation);
        if (reason != null) {
            throw new IllegalStateException(reason);
        }
        return new Autopilot(mission, simulation);
    }

    /**
     * Decides what the engine does for the next physics step.
     */
    public void beforeStep() {
        if (!isActive()) {
            return;
        }
        if (simulation.hasCrashed()) {
            abort("crashed into " + simulation.getCrashedInto().getName());
            return;
        }
        if (simulation.getSimulationTime() - startTime > MAX_TRIP_TIME) {
            abort("missed " + destination.getName());
            return;
        }
        switch (phase) {
            case WAITING:
                if (mission == Mission.TO_MOON) {
                    waitForLaunchWindow();
                } else {
                    waitForEscapePoint();
                }
                break;
            case DEPARTURE_BURN:
                continueDepartureBurn();
                break;
            case COASTING:
                coast();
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

    // ---------- 1. waiting ----------

    private void waitForLaunchWindow() {
        LunarTransfer plan = LunarTransfer.plan(ship, earth, moon, LUNAR_ORBIT_ALTITUDE);
        double startIn = plan.getTimeToBurnStart();
        remainingSimTime = startIn;
        status = label() + "waiting for launch window, burn in " + formatDuration(startIn);
        if (startIn <= 0) {
            // burn until the orbit reaches out to the aim point; the coast corrections clean up the rest
            burnTarget = plan.getTargetApoapsis();
            burnCap = plan.getDepartureDeltaV() * 1.1;
            beginBurn(Phase.DEPARTURE_BURN, BurnMode.PROGRADE);
        }
    }

    /**
     * Leaving the Moon: escape on a hyperbola whose outgoing direction points
     * backwards along the Moon's path, so the ship is left slower than the Moon
     * and falls toward Earth. On a hyperbola the outgoing direction is
     * nu_inf = acos(-1 / e) past periapsis, so the burn happens nu_inf before it.
     */
    private void waitForEscapePoint() {
        double moonMu = Constants.GRAVITATIONAL_CONSTANT * moon.getMass();
        Vector2D r = ship.getPosition().subtract(moon.getPosition());
        Vector2D v = ship.getVelocity().subtract(moon.getVelocity());
        double orbitDirection = r.cross(v) >= 0 ? 1.0 : -1.0;
        double vInf = returnArrivalSpeed();
        double escapeSpeed = Math.sqrt(vInf * vInf + 2 * moonMu / r.magnitude());
        double deltaV = escapeSpeed - v.magnitude();
        double eccentricity = 1 + r.magnitude() * vInf * vInf / moonMu;
        double asymptoteAngle = Math.acos(-1.0 / eccentricity);

        Vector2D backwards = moon.getVelocity().subtract(earth.getVelocity()).normalize().negate();
        Vector2D burnPoint = backwards.rotate(-orbitDirection * asymptoteAngle);
        double angleToGo = orbitDirection * Math.atan2(r.cross(burnPoint), r.dot(burnPoint));
        if (angleToGo < 0) {
            angleToGo += 2 * Math.PI;
        }
        double angularRate = Math.abs(r.cross(v)) / r.magnitudeSquared();
        double startIn = angleToGo / angularRate - Spacecraft.burnDuration(deltaV) / 2;
        remainingSimTime = Math.max(0, startIn);
        status = label() + "waiting for departure point, burn in " + formatDuration(startIn);
        // start once the countdown reaches zero, or if it wrapped round (the point just went by)
        boolean wrapped = !Double.isNaN(previousStartIn) && startIn > previousStartIn + 60;
        previousStartIn = startIn;
        if (startIn <= 0 || wrapped) {
            burnTarget = deltaV;
            beginBurn(Phase.DEPARTURE_BURN, BurnMode.PROGRADE);
            continueExactBurn(null);
        }
    }

    /**
     * Speed relative to the Moon needed after escaping so that, back in Earth's
     * frame, the ship is at the high point of a transfer orbit down to the target.
     */
    private double returnArrivalSpeed() {
        double earthMu = Constants.GRAVITATIONAL_CONSTANT * earth.getMass();
        double moonDistance = moon.getPosition().distanceTo(earth.getPosition());
        double transferA = (moonDistance + targetRadius) / 2;
        double apoapsisSpeed = Math.sqrt(earthMu * (2 / moonDistance - 1 / transferA));
        double moonSpeed = moon.getVelocity().subtract(earth.getVelocity()).magnitude();
        return moonSpeed - apoapsisSpeed;
    }

    // ---------- 2. departure ----------

    private void continueDepartureBurn() {
        if (mission == Mission.TO_MOON) {
            OrbitalElements orbit = OrbitalElements.of(ship, earth);
            remainingSimTime = Spacecraft.burnDuration(burnCap / 1.1 - ship.getBurnDeltaV());
            status = label() + String.format("departure burn, %,.0f m/s", ship.getBurnDeltaV());
            if (orbit.getApoapsis() >= burnTarget || ship.getBurnDeltaV() >= burnCap) {
                endBurn();
                startCoast();
            }
        } else {
            continueExactBurn(null);
            if (phase == Phase.DEPARTURE_BURN) {
                status = label() + String.format("escape burn, %,.0f / %,.0f m/s", ship.getBurnDeltaV(), burnTarget);
            } else {
                startCoast();
            }
        }
    }

    // ---------- 3. coasting ----------

    private void startCoast() {
        phase = Phase.COASTING;
        phaseRealSeconds = 0;
        updateExpectedArrival(predict(0.0));
    }

    private void coast() {
        double distanceFromStart = mission == Mission.TO_MOON
                ? ship.getPosition().distanceTo(earth.getPosition())
                : ship.getPosition().distanceTo(moon.getPosition());
        double distanceToGo = ship.getPosition().distanceTo(destination.getPosition());
        // first correction once well clear of the start, second when getting close
        boolean firstDue = correctionsDone == 0 && distanceFromStart > 100_000_000;
        boolean secondDue = correctionsDone == 1 && distanceToGo < 120_000_000;
        if (firstDue || secondDue) {
            correctionsDone++;
            double correction = solveCorrection();
            if (Math.abs(correction) >= MIN_CORRECTION) {
                burnTarget = Math.abs(correction);
                beginBurn(Phase.CORRECTION_BURN, correction > 0 ? BurnMode.PROGRADE : BurnMode.RETROGRADE);
                continueExactBurn(Phase.COASTING);
                status = label() + String.format("course correction, %.2f m/s", correction);
                return;
            }
        }

        if (simulation.getReferenceBody() == destination) {
            OrbitalElements orbit = OrbitalElements.of(ship, destination);
            double periapsisSpeed = Math.sqrt(orbit.getMu() * (2 / orbit.getPeriapsis() - 1 / orbit.getSemiMajorAxis()));
            double captureDeltaV = periapsisSpeed - Math.sqrt(orbit.getMu() / orbit.getPeriapsis());
            double startIn = orbit.getTimeToPeriapsis() - Spacecraft.burnDuration(captureDeltaV) / 2;
            remainingSimTime = Math.max(0, startIn);
            status = label() + "approaching " + destination.getName() + ", capture in " + formatDuration(startIn);
            if (startIn <= 0) {
                burnCap = captureDeltaV * 1.5;
                lastEccentricity = Double.POSITIVE_INFINITY;
                beginBurn(Phase.CAPTURE_BURN, BurnMode.RETROGRADE);
            }
            return;
        }
        remainingSimTime = Double.isNaN(expectedCaptureTime)
                ? 86400 : Math.max(0, expectedCaptureTime - simulation.getSimulationTime());
        status = label() + "coasting to " + destination.getName() + ", arrive in " + formatDuration(remainingSimTime);
    }

    private TrajectoryPredictor.Prediction predict(double progradeDeltaV) {
        double duration = Double.isNaN(expectedCaptureTime)
                ? 7 * 86400
                : Math.max(86400, 1.5 * (expectedCaptureTime - simulation.getSimulationTime()));
        return TrajectoryPredictor.predict(simulation, Math.min(duration, 8 * 86400),
                TrajectoryPredictor.DEFAULT_MAX_STEPS, progradeDeltaV);
    }

    private void updateExpectedArrival(TrajectoryPredictor.Prediction prediction) {
        expectedCaptureTime = simulation.getSimulationTime() + prediction.getClosestApproachTime(destination);
    }

    /**
     * Finds the burn that makes the predicted closest approach land on the target
     * radius, on the target side. Brackets a sign change, then bisects.
     * @return signed delta-v, or 0 if no burn within range does it
     */
    private double solveCorrection() {
        double atZero = aimError(0.0);
        if (Math.abs(atZero) < AIM_TOLERANCE) {
            return 0.0;
        }
        double low = 0.0;
        double high = Double.NaN;
        double lowError = atZero;
        for (double step = 0.5; step <= MAX_CORRECTION; step *= 2) {
            for (double candidate : new double[] {step, -step}) {
                double error = aimError(candidate);
                if (Math.signum(error) != Math.signum(atZero)) {
                    high = candidate;
                    low = candidate / 2;
                    lowError = aimError(low);
                    if (Math.signum(lowError) != Math.signum(atZero)) {
                        low = 0.0;
                        lowError = atZero;
                    }
                    break;
                }
            }
            if (!Double.isNaN(high)) {
                break;
            }
        }
        if (Double.isNaN(high)) {
            return 0.0;
        }
        double mid = high;
        for (int i = 0; i < 40; i++) {
            mid = (low + high) / 2;
            double error = aimError(mid);
            if (Math.abs(error) < AIM_TOLERANCE) {
                break;
            }
            if (Math.signum(error) == Math.signum(lowError)) {
                low = mid;
                lowError = error;
            } else {
                high = mid;
            }
        }
        updateExpectedArrival(predict(mid));
        return mid;
    }

    private double aimError(double progradeDeltaV) {
        TrajectoryPredictor.Prediction prediction = predict(progradeDeltaV);
        return prediction.getSignedClosestDistance(destination) - targetSide * targetRadius;
    }

    // ---------- 4. capture ----------

    private void continueCaptureBurn() {
        OrbitalElements orbit = OrbitalElements.of(ship, destination);
        double eccentricity = orbit.getEccentricity();
        remainingSimTime = Spacecraft.burnDuration(Math.max(0, burnCap / 1.5 - ship.getBurnDeltaV()));
        status = label() + String.format("capture burn, %,.0f m/s", ship.getBurnDeltaV());
        // keep slowing until the orbit is as round as it gets (eccentricity stops falling)
        boolean roundest = orbit.isBound() && eccentricity > lastEccentricity;
        lastEccentricity = eccentricity;
        if (roundest || eccentricity < 0.0005 || ship.getBurnDeltaV() >= burnCap) {
            endBurn();
            phase = Phase.DONE;
            status = String.format("Arrived: orbiting %s at %,.0f km (%,.0f m/s used)", destination.getName(),
                    (orbit.getSemiMajorAxis() - destination.getRadius()) / 1000, ship.getTotalDeltaV());
        }
    }

    // ---------- burns ----------

    private void beginBurn(Phase burnPhase, BurnMode mode) {
        ship.setBurnMode(BurnMode.NONE);
        ship.setBurnMode(mode);
        ship.setThrottle(1.0);
        phase = burnPhase;
        phaseRealSeconds = 0;
    }

    /**
     * Burns until exactly burnTarget m/s is used, throttling the last step.
     * @param next phase after the burn, or null to leave it to the caller
     */
    private void continueExactBurn(Phase next) {
        double remaining = burnTarget - ship.getBurnDeltaV();
        remainingSimTime = Spacecraft.burnDuration(remaining);
        if (remaining <= 1e-9) {
            endBurn();
            if (next != null) {
                phase = next;
            } else {
                phase = Phase.COASTING;
            }
            return;
        }
        double fullStep = Spacecraft.THRUST_ACCELERATION * simulation.getTimeStep();
        ship.setThrottle(Math.min(1.0, remaining / fullStep));
    }

    private void endBurn() {
        ship.setBurnMode(BurnMode.NONE);
        ship.setThrottle(1.0);
    }

    // ---------- control ----------

    public void cancel() {
        if (isActive()) {
            endBurn();
            phase = Phase.CANCELLED;
            status = label() + "cancelled";
        }
    }

    private void abort(String reason) {
        endBurn();
        phase = Phase.ABORTED;
        status = label() + "aborted, " + reason;
    }

    /**
     * Counts real seconds, so the suggested warp can keep each part on schedule.
     */
    public void frame(double realSeconds) {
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
        return Math.max(TimeWarp.MIN_WARP, Math.min(MAX_WARP, Math.round(warp)));
    }

    /**
     * Burns need short steps to end accurately; coasting can use any step.
     */
    public double getMaxTimeStep() {
        boolean burning = phase == Phase.DEPARTURE_BURN || phase == Phase.CORRECTION_BURN || phase == Phase.CAPTURE_BURN;
        return burning ? BURN_TIME_STEP : Double.POSITIVE_INFINITY;
    }

    public boolean isActive() {
        return phase != Phase.DONE && phase != Phase.CANCELLED && phase != Phase.ABORTED;
    }

    public Phase getPhase() {
        return phase;
    }

    public Mission getMission() {
        return mission;
    }

    public String getStatus() {
        return status;
    }

    public int getCorrectionsDone() {
        return correctionsDone;
    }

    private String label() {
        return mission == Mission.TO_MOON ? "To Moon: " : "To Earth: ";
    }

    private static String formatDuration(double seconds) {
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
