import java.util.List;

/**
 * MoonAutopilot class
 * Flies between a planet and one of its moons: from a low orbit around the
 * planet out to the moon (TO_MOON, like Earth to the Moon), or from an orbit
 * around the moon back down to the planet (TO_PLANET).
 *
 * Going out it waits for the launch window from LunarTransfer and burns
 * prograde until the orbit reaches the aim point. Coming back it escapes the
 * moon backwards along the moon's path, so it falls toward the planet. On the
 * way it makes two course corrections, both prograde or retrograde: once well
 * clear of where it started, and again when getting close.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */

final class MoonAutopilot extends Autopilot {
    // when the two course corrections happen, as fractions of the moon's distance from its planet
    private static final double FIRST_CORRECTION_FRACTION = 0.26;
    private static final double SECOND_CORRECTION_FRACTION = 0.31;

    private final CelestialBody planet;
    private final CelestialBody moon;

    MoonAutopilot(Mission mission, Simulation simulation, Spacecraft ship, CelestialBody moon) {
        super(mission, simulation, ship, destinationOf(mission, simulation, moon),
                radiusAround(destinationOf(mission, simulation, moon)), sideOf(simulation, moon), MAX_TRIP_TIME);
        this.moon = moon;
        this.planet = simulation.getParent(moon);
    }

    private static CelestialBody destinationOf(Mission mission, Simulation simulation, CelestialBody moon) {
        return mission == Mission.TO_MOON ? moon : simulation.getParent(moon);
    }

    private static double radiusAround(CelestialBody body) {
        return body.getRadius() + TransferPlanner.captureAltitude(body);
    }

    /**
     * Arrive going the same way round as the moon goes round its planet. Sides
     * are measured round the trip's normal, the moon's own orbit normal, so that
     * is always the positive way.
     */
    private static double sideOf(Simulation simulation, CelestialBody moon) {
        return 1.0;
    }

    /**
     * Both ways the trip is in the moon's orbit plane.
     */
    @Override
    protected Vector3D tripNormal() {
        return OrbitalElements.orbitNormal(moon, planet);
    }

    // ---------- whether it can go ----------

    /**
     * See Autopilot.defaultMoon. A moon here is a body whose planet is not the
     * top body (the Sun): this flies between a planet and its moons, not to or from the Sun.
     */
    static CelestialBody chooseMoon(Mission mission, Simulation simulation, Spacecraft ship) {
        if (mission == null || simulation == null || ship == null) {
            throw new IllegalArgumentException("Mission, simulation and ship cannot be null");
        }
        CelestialBody reference = simulation.getReferenceBody(ship);
        if (mission == Mission.TO_MOON) {
            if (simulation.getParent(reference) != null) {
                List<CelestialBody> moons = simulation.getChildren(reference);
                if (!moons.isEmpty()) {
                    return moons.get(0);
                }
            }
        } else if (isMoon(simulation, reference)) {
            return reference;
        }
        for (CelestialBody body : simulation.getCelestialBodies()) {
            if (isMoon(simulation, body)) {
                return body;
            }
        }
        return null;
    }

    /**
     * A body is a moon if its parent is not the top body: the Moon (around Earth) is, Earth (around the Sun) is not.
     */
    private static boolean isMoon(Simulation simulation, CelestialBody body) {
        CelestialBody parent = simulation.getParent(body);
        return parent != null && simulation.getParent(parent) != null;
    }

    /**
     * See Autopilot.whyCannotStart.
     */
    static String whyCannotGo(Mission mission, Simulation simulation, Spacecraft ship, CelestialBody moon) {
        if (mission == null || simulation == null || ship == null) {
            throw new IllegalArgumentException("Mission, simulation and ship cannot be null");
        }
        if (!simulation.getShips().contains(ship)) {
            throw new IllegalArgumentException("Ship is not part of this simulation");
        }
        if (moon == null) {
            return "No moon in this scenario (try 4, 5 or 6)";
        }
        CelestialBody planet = simulation.getParent(moon);
        if (planet == null) {
            return moon.getName() + " does not orbit anything";
        }
        if (simulation.getParent(planet) == null) {
            return "The autopilot only flies between a planet and its moons, not " + planet.getName();
        }
        if (simulation.hasCrashed(ship)) {
            return "The ship has crashed";
        }
        CelestialBody reference = simulation.getReferenceBody(ship);
        if (mission == Mission.TO_MOON) {
            if (reference != planet) {
                return "Must be orbiting " + planet.getName();
            }
            OrbitalElements orbit = OrbitalElements.of(ship, planet);
            double moonDistance = moon.getPosition().distanceTo(planet.getPosition());
            if (!orbit.isBound() || orbit.getApoapsis() > moonDistance / 2) {
                return "Must be in a low orbit around " + planet.getName();
            }
        } else {
            if (reference != moon) {
                return "Must be orbiting " + moon.getName();
            }
            if (!OrbitalElements.of(ship, moon).isBound()) {
                return "Must be in orbit around " + moon.getName();
            }
        }
        return null;
    }

    // ---------- 1. waiting ----------

    @Override
    protected void waitToDepart() {
        if (getMission() == Mission.TO_MOON) {
            waitForLaunchWindow();
        } else {
            // backwards along the moon's path, so the ship falls toward the planet
            Vector3D backwards = moon.getVelocity().subtract(planet.getVelocity()).normalize().negate();
            waitForEscapePoint(moon, backwards, returnArrivalSpeed(), "waiting for departure point");
        }
    }

    private void waitForLaunchWindow() {
        LunarTransfer plan = LunarTransfer.plan(ship, planet, moon, TransferPlanner.captureAltitude(moon));
        double startIn = plan.getTimeToBurnStart();
        remainingSimTime = startIn;
        nextEventIn = startIn;
        status = label() + "waiting for launch window, burn in " + formatDuration(startIn);
        if (startIn <= 0) {
            // burn until the orbit reaches out to the aim point; the coast corrections clean up the rest
            burnTarget = plan.getTargetApoapsis();
            burnCap = plan.getDepartureDeltaV() * 1.1;
            beginBurn(Phase.DEPARTURE_BURN, BurnMode.PROGRADE);
            logMath("Launch window reached",
                    String.format("%s lead φ = %.1f°, needed θ = %.1f°", moon.getName(),
                            Math.toDegrees(plan.getCurrentPhase()), Math.toDegrees(plan.getRequiredPhase())),
                    String.format("burn prograde until apoapsis = %s km (about %s m/s)",
                            MathSheet.km(plan.getTargetApoapsis()), MathSheet.num(plan.getDepartureDeltaV())));
        }
    }

    /**
     * Speed relative to the moon needed after escaping so that, back in the
     * planet's frame, the ship is at the high point of a transfer orbit down to the target.
     */
    private double returnArrivalSpeed() {
        double planetMu = Constants.GRAVITATIONAL_CONSTANT * planet.getMass();
        double moonDistance = moon.getPosition().distanceTo(planet.getPosition());
        double transferA = (moonDistance + targetRadius) / 2;
        double apoapsisSpeed = Math.sqrt(planetMu * (2 / moonDistance - 1 / transferA));
        double moonSpeed = moon.getVelocity().subtract(planet.getVelocity()).magnitude();
        return moonSpeed - apoapsisSpeed;
    }

    // ---------- 2. departure ----------

    @Override
    protected void continueDeparture() {
        if (getMission() != Mission.TO_MOON) {
            continueExactDeparture("escape burn");
            return;
        }
        // burnTarget is the apoapsis to reach
        OrbitalElements orbit = OrbitalElements.of(ship, planet);
        remainingSimTime = Spacecraft.burnDuration(burnCap / 1.1 - ship.getBurnDeltaV());
        status = label() + String.format("departure burn, %,.0f m/s", ship.getBurnDeltaV());
        if (orbit.getApoapsis() >= burnTarget || ship.getBurnDeltaV() >= burnCap) {
            endBurn();
            startCoast();
        }
    }

    // ---------- 3. coasting ----------

    @Override
    protected void onCoastStart() {
        TrajectoryPredictor.Prediction prediction = TrajectoryPredictor.predict(simulation, ship, 7 * 86400,
                TrajectoryPredictor.DEFAULT_MAX_STEPS, new Vector3D(0, 0));
        expectedCaptureTime = simulation.getSimulationTime() + prediction.getClosestApproachTime(destination);
    }

    @Override
    protected void coast() {
        double distanceFromStart = getMission() == Mission.TO_MOON
                ? ship.getPosition().distanceTo(planet.getPosition())
                : ship.getPosition().distanceTo(moon.getPosition());
        double distanceToGo = ship.getPosition().distanceTo(destination.getPosition());
        double moonDistance = moon.getPosition().distanceTo(planet.getPosition());
        // first correction once well clear of the start, second when getting close
        // (for the Moon: about 100,000 km out and 120,000 km to go)
        boolean firstDue = correctionsDone == 0 && distanceFromStart > FIRST_CORRECTION_FRACTION * moonDistance;
        boolean secondDue = correctionsDone == 1 && distanceToGo < SECOND_CORRECTION_FRACTION * moonDistance;
        if (firstDue || secondDue) {
            correctionsDone++;
            if (correct(CourseCorrection.forMoonTrip(simulation, ship, destination, targetRadius, targetSide,
                    tripNormal(), expectedCaptureTime))) {
                return;
            }
        }
        if (approachForCapture()) {
            return;
        }
        remainingSimTime = Double.isNaN(expectedCaptureTime)
                ? 86400 : Math.max(0, expectedCaptureTime - simulation.getSimulationTime());
        status = label() + "coasting to " + destination.getName() + ", arrive in " + formatDuration(remainingSimTime);
    }
}
