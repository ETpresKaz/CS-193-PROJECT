/**
 * CourseCorrection class
 * Finds the small burn that puts a coasting ship's closest approach to its
 * destination on the target radius, by "shooting": predict the path after a
 * trial burn, see how far off the closest approach lands, and bisect.
 *
 * It works on its own copy of the simulation (Simulation.snapshot), taken
 * when it is made, so solve() can run on another thread while the real
 * simulation is drawn and handles keys. Each search runs dozens of predicted
 * paths, which can take a good fraction of a second.
 *
 * Near the destination paths are predicted with full gravity
 * (TrajectoryPredictor). On a long trip between planets they are predicted on
 * the forecast instead (Ephemeris), which is much faster over months.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */

final class CourseCorrection {
    // closer than this to the target radius needs no correction
    static final double AIM_TOLERANCE = 5_000;
    // the largest correction tried on a trip to or from a moon
    static final double MAX_MOON_CORRECTION = 300.0;
    // between planets a small error at the start grows over months, so corrections can be bigger
    static final double MAX_PLANET_CORRECTION = 2000.0;
    private static final int BISECTION_STEPS = 40;

    /**
     * The answer: which way to burn and how much (negative = the opposite way),
     * and what the prediction says will happen after it.
     * @param targetSide which way round the destination to arrive (+1 counterclockwise, -1 clockwise)
     * @param predictedMiss closest distance to the destination's center after the burn
     * @param approachTime simulation time of that closest approach
     * @param paths how many predicted paths the search ran
     */
    record Result(BurnMode axis, double deltaV, double targetSide, double predictedMiss, double approachTime, int paths,
            boolean onForecast) {
        /**
         * @return the burn mode that pushes the right way along the axis
         */
        BurnMode mode() {
            if (axis == BurnMode.PROGRADE) {
                return deltaV >= 0 ? BurnMode.PROGRADE : BurnMode.RETROGRADE;
            }
            return deltaV >= 0 ? BurnMode.RADIAL_OUT : BurnMode.RADIAL_IN;
        }
    }

    // everything below belongs to the copy, never the real simulation
    private final Simulation simulation;
    private final Spacecraft ship;
    private final CelestialBody destination;
    private final double targetRadius;
    private double targetSide;
    private final double expectedArrival;
    private final double maxDeltaV;
    // between planets: also try radial burns, and keep the one with the smallest total cost
    private final boolean tryRadial;
    // set to predict on the forecast around this body (the Sun, or a moon's planet) instead of with full gravity
    private final CelestialBody forecastCenter;
    private final double transferTime;
    private Ephemeris forecast;
    private int paths = 0;
    private double lastApproachTime = Double.NaN;
    private double lastApproachSpeed = Double.NaN;

    private CourseCorrection(Simulation real, Spacecraft realShip, CelestialBody realDestination, double targetRadius,
            double targetSide, double expectedArrival, double maxDeltaV, boolean tryRadial, CelestialBody realCenter,
            double transferTime) {
        this.simulation = real.snapshot(realShip);
        this.ship = simulation.getShip();
        this.destination = simulation.getBody(realDestination.getName());
        this.targetRadius = targetRadius;
        this.targetSide = targetSide;
        this.expectedArrival = expectedArrival;
        this.maxDeltaV = maxDeltaV;
        this.tryRadial = tryRadial;
        this.forecastCenter = realCenter == null ? null : simulation.getBody(realCenter.getName());
        this.transferTime = transferTime;
    }

    /**
     * A correction on the way to or from a moon: prograde or retrograde only, predicted with full gravity.
     * @param expectedArrival when the ship should reach the destination (NaN if not known yet)
     */
    static CourseCorrection forMoonTrip(Simulation simulation, Spacecraft ship, CelestialBody destination,
            double targetRadius, double targetSide, double expectedArrival) {
        return new CourseCorrection(simulation, ship, destination, targetRadius, targetSide, expectedArrival,
                MAX_MOON_CORRECTION, false, null, Double.NaN);
    }

    /**
     * A correction between two planets, or two moons of one planet.
     * @param targetSide 0 to arrive round whichever side the ship is already heading for
     * @param center the body both orbit, to predict on its forecast; null to predict with full gravity
     * @param transferTime how long the whole trip takes
     */
    static CourseCorrection forSiblingTrip(Simulation simulation, Spacecraft ship, CelestialBody destination,
            double targetRadius, double targetSide, double expectedArrival, CelestialBody center, double transferTime) {
        return new CourseCorrection(simulation, ship, destination, targetRadius, targetSide, expectedArrival,
                MAX_PLANET_CORRECTION, true, center, transferTime);
    }

    /**
     * Finds the correction. Safe to call on another thread.
     * @return the correction, with deltaV 0 if none is needed or none works
     */
    Result solve() {
        Result best = search();
        // one more prediction, with the chosen burn, for when and how close the ship arrives
        double miss = signedClosest(direction(best.axis()).scale(best.deltaV()));
        int searched = paths - 1;
        double arrival = Double.isNaN(lastApproachTime) ? expectedArrival : lastApproachTime;
        return new Result(best.axis(), best.deltaV(), targetSide, Math.abs(miss), arrival, searched, forecastCenter != null);
    }

    /**
     * Finds the smallest burn that puts the predicted closest approach on the
     * target radius. Moon trips only burn prograde/retrograde. Between planets
     * that is not always enough (the transfer runs almost alongside the target's
     * orbit, so a speed change moves the meeting time as much as the aim), so
     * radial burns are tried as well and only answers that land are kept. Of
     * those, the one with the smallest total is used: the correction plus the
     * capture burn it leads to (a sideways nudge can hit the target on a crossing
     * path, which arrives much faster than the gentle Hohmann arrival).
     */
    private Result search() {
        double raw = signedClosest(new Vector2D(0, 0));
        if (targetSide == 0) {
            // arrive round whichever side the ship is already heading for
            targetSide = raw >= 0 ? 1.0 : -1.0;
        }
        double atZero = raw - targetSide * targetRadius;
        if (Math.abs(atZero) < AIM_TOLERANCE) {
            return none();
        }
        if (!tryRadial) {
            double deltaV = solveAlong(direction(BurnMode.PROGRADE), atZero);
            return Double.isNaN(deltaV) ? none() : answer(BurnMode.PROGRADE, deltaV);
        }
        Result best = null;
        double bestCost = Double.POSITIVE_INFINITY;
        for (BurnMode axis : new BurnMode[] {BurnMode.PROGRADE, BurnMode.RADIAL_OUT}) {
            Vector2D way = direction(axis);
            double deltaV = solveAlong(way, atZero);
            // a bracket can close on a jump (the closest approach switching to another
            // moment) instead of a real hit: keep only answers that land
            if (Double.isNaN(deltaV)
                    || Math.abs(aimError(way.scale(deltaV))) > Math.max(10 * AIM_TOLERANCE, 0.2 * targetRadius)) {
                continue;
            }
            double cost = Math.abs(deltaV) + captureCost(lastApproachSpeed);
            if (best == null || cost < bestCost) {
                best = answer(axis, deltaV);
                bestCost = cost;
            }
            if (forecastCenter == null) {
                // each full-gravity prediction is slow: stop at the first that works
                break;
            }
        }
        return best == null ? none() : best;
    }

    private Result none() {
        return answer(BurnMode.PROGRADE, 0.0);
    }

    private Result answer(BurnMode axis, double deltaV) {
        return new Result(axis, deltaV, targetSide, Double.NaN, Double.NaN, paths, forecastCenter != null);
    }

    /**
     * Brackets a sign change of the aim error along one burn direction, then bisects.
     * @return the signed delta-v, or NaN if no burn up to the limit changes the sign
     */
    private double solveAlong(Vector2D way, double atZero) {
        double low = 0.0;
        double high = Double.NaN;
        double lowError = atZero;
        for (double step = 0.5; step <= maxDeltaV && Double.isNaN(high); step *= 2) {
            for (double candidate : new double[] {step, -step}) {
                if (Math.signum(aimError(way.scale(candidate))) != Math.signum(atZero)) {
                    high = candidate;
                    low = candidate / 2;
                    lowError = aimError(way.scale(low));
                    if (Math.signum(lowError) != Math.signum(atZero)) {
                        low = 0.0;
                        lowError = atZero;
                    }
                    break;
                }
            }
        }
        if (Double.isNaN(high)) {
            return Double.NaN;
        }
        double mid = high;
        for (int i = 0; i < BISECTION_STEPS; i++) {
            mid = (low + high) / 2;
            double error = aimError(way.scale(mid));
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
        return mid;
    }

    private double aimError(Vector2D deltaV) {
        return signedClosest(deltaV) - targetSide * targetRadius;
    }

    /**
     * Burn to go from passing the target at this speed to a circular orbit at the target radius, or 0 if unknown.
     */
    private double captureCost(double speed) {
        if (Double.isNaN(speed)) {
            return 0;
        }
        double mu = Constants.GRAVITATIONAL_CONSTANT * destination.getMass();
        return Math.abs(speed - Math.sqrt(mu / targetRadius));
    }

    /**
     * @return the way the engine pushes in a burn mode, measured against the body being orbited
     */
    private Vector2D direction(BurnMode mode) {
        CelestialBody reference = simulation.getReferenceBody(ship);
        Vector2D way = mode == BurnMode.PROGRADE
                ? ship.getVelocity().subtract(reference.getVelocity())
                : ship.getPosition().subtract(reference.getPosition());
        return way.magnitudeSquared() == 0 ? new Vector2D(0, 0) : way.normalize();
    }

    /**
     * Predicted closest distance to the destination's center (signed for which
     * way round) after an instant burn: on the forecast when far away, otherwise
     * with full gravity.
     */
    private double signedClosest(Vector2D deltaV) {
        paths++;
        double now = simulation.getSimulationTime();
        if (forecastCenter == null) {
            double duration = Double.isNaN(expectedArrival) ? 7 * 86400 : Math.max(86400, 1.5 * (expectedArrival - now));
            TrajectoryPredictor.Prediction prediction = TrajectoryPredictor.predict(simulation, ship,
                    Math.min(duration, 8 * 86400), TrajectoryPredictor.DEFAULT_MAX_STEPS, deltaV);
            lastApproachTime = now + prediction.getClosestApproachTime(destination);
            lastApproachSpeed = Double.NaN;
            return prediction.getSignedClosestDistance(destination);
        }
        double lookAhead = Math.max(Math.min(30 * 86400, 2 * transferTime), 1.5 * (expectedArrival - now));
        if (forecast == null) {
            forecast = Ephemeris.of(simulation, forecastCenter, lookAhead + 2 * Ephemeris.MAX_SAMPLE_INTERVAL);
        }
        Vector2D velocity = ship.getVelocity().add(deltaV);
        InterplanetaryTransfer.Approach approach = InterplanetaryTransfer.predictClosestApproach(forecast,
                forecast.indexOf(destination), ship.getPosition(), velocity, now, lookAhead);
        lastApproachTime = approach.time();
        lastApproachSpeed = approach.speed();
        return approach.signedDistance();
    }
}
