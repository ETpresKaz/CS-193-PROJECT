/**
 * CourseCorrection class
 * Finds the small burn that puts a coasting ship's closest approach to its
 * destination on the target radius, by "shooting": predict the path after a
 * trial burn, see how far off the closest approach lands, and bisect.
 *
 * The miss is measured on the B-plane: the plane through the destination at
 * right angles to the ship's incoming asymptote, the straight line it would
 * follow if the destination had no gravity. Where it crosses that plane, the
 * B-vector, moves smoothly as the burn changes; the closest point of the bent
 * path does not. From the ship's position r and velocity v relative to the
 * destination at closest approach (mu = G M of the destination):
 *
 *   v_inf^2 = v^2 - 2 mu / r,   h = r x v,   e = ((v^2 - mu / r) r - (r . v) v) / mu
 *   incoming asymptote   S = e / |e|^2 + sqrt(1 - 1 / |e|^2) (h / |h|) x (e / |e|)
 *   B-vector             B = (|h| / v_inf) S x (h / |h|)
 *   T = S x n / |S x n|  across:  B_T = B . T   (beside the destination, in the trip's plane n)
 *   R = S x T            over:    B_R = B . R   (above or below the trip's plane)
 *
 * In a flat world B_T is positive passing counterclockwise round the destination
 * and B_R is 0. To swing past at the target radius r_p the B-vector has to be
 *
 *   b = r_p sqrt(1 + 2 mu / (r_p v_inf^2))
 *
 * long, so the aim is B_T = side x b and B_R = 0. (A path that is not on a
 * hyperbola round the destination is measured by its closest point instead.) First an in-plane burn (prograde, or radial between planets) is
 * found for B_T alone, by bracketing and bisection. Then, where the height is
 * to be fixed too, Newton's method moves the in-plane burn and a normal burn
 * together until both land. If that fails, the in-plane answer alone is used
 * and the height is left for a later correction.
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
 * @version 2.0
 * @since 2026-12-15
 */

final class CourseCorrection {
    // closer than this to the target radius (and to the trip's plane) needs no correction
    static final double AIM_TOLERANCE = 5_000;
    // the largest correction tried on a trip to or from a moon
    static final double MAX_MOON_CORRECTION = 300.0;
    // between planets a small error at the start grows over months, so corrections can be bigger
    static final double MAX_PLANET_CORRECTION = 2000.0;
    private static final int BISECTION_STEPS = 40;
    // Newton steps when solving across and over together, and the burn used to measure how each moves them
    private static final int NEWTON_STEPS = 12;
    private static final double JACOBIAN_STEP = 1.0;

    /**
     * The answer: how much to burn along the in-plane axis and along the normal
     * (negative = the opposite way), and what the prediction says will happen after it.
     * @param targetSide which way round the destination to arrive (+1 counterclockwise round the trip's normal, -1 clockwise)
     * @param predictedMiss closest distance to the destination's center after the burn
     * @param predictedHeight how far above (+) or below the trip's plane the ship passes, B_R
     * @param approachTime simulation time of that closest approach
     * @param paths how many predicted paths the search ran
     */
    record Result(BurnMode axis, double deltaV, double normalDeltaV, double targetSide, double predictedMiss,
            double predictedHeight, double approachTime, int paths, boolean onForecast) {
        /**
         * @return the burn mode that pushes the right way along the in-plane axis
         */
        BurnMode mode() {
            if (axis == BurnMode.PROGRADE) {
                return deltaV >= 0 ? BurnMode.PROGRADE : BurnMode.RETROGRADE;
            }
            return deltaV >= 0 ? BurnMode.RADIAL_OUT : BurnMode.RADIAL_IN;
        }

        /**
         * @return the burn mode that pushes the right way along the normal
         */
        BurnMode normalMode() {
            return normalDeltaV >= 0 ? BurnMode.NORMAL : BurnMode.ANTI_NORMAL;
        }
    }

    /**
     * Where a predicted path passes the destination, on the B-plane.
     */
    private record Miss(double across, double over, double targetAcross, double distance, double time, double speed) { }

    // everything below belongs to the copy, never the real simulation
    private final Simulation simulation;
    private final Spacecraft ship;
    private final CelestialBody destination;
    private final double targetRadius;
    private double targetSide;
    private final Vector3D tripNormal;
    private final double expectedArrival;
    private final double maxDeltaV;
    // between planets: also try radial burns, and keep the one with the smallest total cost
    private final boolean tryRadial;
    // whether to fix the height off the trip's plane with a normal burn this time
    private final boolean allowNormal;
    // set to predict on the forecast around this body (the Sun, or a moon's planet) instead of with full gravity
    private final CelestialBody forecastCenter;
    private final double transferTime;
    private Ephemeris forecast;
    private int paths = 0;

    private CourseCorrection(Simulation real, Spacecraft realShip, CelestialBody realDestination, double targetRadius,
            double targetSide, Vector3D tripNormal, double expectedArrival, double maxDeltaV, boolean tryRadial,
            boolean allowNormal, CelestialBody realCenter, double transferTime) {
        this.simulation = real.snapshot(realShip);
        this.ship = simulation.getShip();
        this.destination = simulation.getBody(realDestination.getName());
        this.targetRadius = targetRadius;
        this.targetSide = targetSide;
        this.tripNormal = tripNormal.normalize();
        this.expectedArrival = expectedArrival;
        this.maxDeltaV = maxDeltaV;
        this.tryRadial = tryRadial;
        this.allowNormal = allowNormal;
        this.forecastCenter = realCenter == null ? null : simulation.getBody(realCenter.getName());
        this.transferTime = transferTime;
    }

    /**
     * A correction on the way to or from a moon: prograde or retrograde (plus a
     * normal burn for the tilt), predicted with full gravity.
     * @param tripNormal normal of the plane to arrive in (the moon's orbit)
     * @param expectedArrival when the ship should reach the destination (NaN if not known yet)
     */
    static CourseCorrection forMoonTrip(Simulation simulation, Spacecraft ship, CelestialBody destination,
            double targetRadius, double targetSide, Vector3D tripNormal, double expectedArrival) {
        return new CourseCorrection(simulation, ship, destination, targetRadius, targetSide, tripNormal,
                expectedArrival, MAX_MOON_CORRECTION, false, true, null, Double.NaN);
    }

    /**
     * A correction between two planets, or two moons of one planet.
     * @param targetSide 0 to arrive round whichever side the ship is already heading for
     * @param tripNormal normal of the plane to arrive in (the destination's orbit)
     * @param allowNormal whether to fix the height off the plane now (not right after leaving: on a
     *        transfer of nearly half an orbit, tilting the plane there hardly moves the far end)
     * @param center the body both orbit, to predict on its forecast; null to predict with full gravity
     * @param transferTime how long the whole trip takes
     */
    static CourseCorrection forSiblingTrip(Simulation simulation, Spacecraft ship, CelestialBody destination,
            double targetRadius, double targetSide, Vector3D tripNormal, double expectedArrival, boolean allowNormal,
            CelestialBody center, double transferTime) {
        return new CourseCorrection(simulation, ship, destination, targetRadius, targetSide, tripNormal,
                expectedArrival, MAX_PLANET_CORRECTION, true, allowNormal, center, transferTime);
    }

    /**
     * Finds the correction. Safe to call on another thread.
     * @return the correction, with both burns 0 if none is needed or none works
     */
    Result solve() {
        Result best = search();
        // one more prediction, with the chosen burn, for when and how close the ship arrives
        Miss miss = miss(burn(best.axis(), best.deltaV(), best.normalDeltaV()));
        int searched = paths - 1;
        double arrival = Double.isNaN(miss.time()) ? expectedArrival : miss.time();
        return new Result(best.axis(), best.deltaV(), best.normalDeltaV(), targetSide, miss.distance(), miss.over(),
                arrival, searched, forecastCenter != null);
    }

    /**
     * Finds the smallest burn that puts the predicted closest approach on the
     * target radius and in the trip's plane. Moon trips only burn
     * prograde/retrograde in the plane. Between planets that is not always
     * enough (the transfer runs almost alongside the target's orbit, so a speed
     * change moves the meeting time as much as the aim), so radial burns are
     * tried as well and only answers that land are kept. Of those, the one with
     * the smallest total is used: the correction plus the capture burn it leads
     * to (a sideways nudge can hit the target on a crossing path, which arrives
     * much faster than the gentle Hohmann arrival).
     */
    private Result search() {
        Miss raw = miss(Vector3D.ZERO);
        if (targetSide == 0) {
            // arrive round whichever side the ship is already heading for
            targetSide = raw.across() >= 0 ? 1.0 : -1.0;
        }
        if (Math.abs(acrossError(raw)) < AIM_TOLERANCE && (!allowNormal || Math.abs(raw.over()) < AIM_TOLERANCE)) {
            return none();
        }
        Result best = null;
        double bestCost = Double.POSITIVE_INFINITY;
        BurnMode[] axes = tryRadial ? new BurnMode[] {BurnMode.PROGRADE, BurnMode.RADIAL_OUT}
                : new BurnMode[] {BurnMode.PROGRADE};
        for (BurnMode axis : axes) {
            double[] answer = solveBoth(axis, raw);
            if (answer == null) {
                continue;
            }
            double inPlane = answer[0];
            double normal = answer[1];
            Miss landed = miss(burn(axis, inPlane, normal));
            if (!lands(landed) && normal != 0) {
                // the two didn't settle together: fall back to fixing only across, leaving the height for later
                inPlane = answer[2];
                normal = 0;
                landed = miss(burn(axis, inPlane, 0));
            }
            // a bracket can close on a jump (the closest approach switching to another
            // moment) instead of a real hit: keep only answers that land
            if (!lands(landed)) {
                continue;
            }
            double cost = Math.abs(inPlane) + Math.abs(normal) + captureCost(landed.speed());
            if (best == null || cost < bestCost) {
                best = answer(axis, inPlane, normal);
                bestCost = cost;
            }
            if (forecastCenter == null) {
                // each full-gravity prediction is slow: stop at the first that works
                break;
            }
        }
        return best == null ? none() : best;
    }

    private boolean lands(Miss miss) {
        return Math.abs(acrossError(miss)) <= Math.max(10 * AIM_TOLERANCE, 0.2 * targetRadius);
    }

    /**
     * Solves across with the in-plane axis alone (bracketing and bisection),
     * then, if the height off the plane is to be fixed too, both together with
     * Newton's method: the two misses respond to both burns (a normal burn also
     * shifts the arrival time, which moves across), so fixing one at a time would
     * keep undoing the other. Each Newton step measures how far a small extra
     * burn along each axis moves both misses (a 2 x 2 Jacobian J), solves
     * J dx = -f for the step, and halves the step while it makes the misses worse.
     * @return {in-plane delta-v, normal delta-v, in-plane delta-v with no normal burn},
     *         or null if across can't be hit along this axis
     */
    private double[] solveBoth(BurnMode axis, Miss raw) {
        double acrossOnly = 0;
        if (Math.abs(acrossError(raw)) >= AIM_TOLERANCE) {
            acrossOnly = solve(x -> acrossError(miss(burn(axis, x, 0))), 0, acrossError(raw));
            if (Double.isNaN(acrossOnly)) {
                return null;
            }
        }
        if (!allowNormal) {
            return new double[] {acrossOnly, 0, acrossOnly};
        }
        double[] x = {acrossOnly, 0};
        double[] f = errors(axis, x);
        for (int iteration = 0; iteration < NEWTON_STEPS && !onTarget(f); iteration++) {
            double[] fA = errors(axis, new double[] {x[0] + JACOBIAN_STEP, x[1]});
            double[] fN = errors(axis, new double[] {x[0], x[1] + JACOBIAN_STEP});
            double j11 = (fA[0] - f[0]) / JACOBIAN_STEP;
            double j21 = (fA[1] - f[1]) / JACOBIAN_STEP;
            double j12 = (fN[0] - f[0]) / JACOBIAN_STEP;
            double j22 = (fN[1] - f[1]) / JACOBIAN_STEP;
            double determinant = j11 * j22 - j12 * j21;
            if (determinant == 0 || Double.isNaN(determinant)) {
                break;
            }
            double dx0 = (-f[0] * j22 + f[1] * j12) / determinant;
            double dx1 = (-f[1] * j11 + f[0] * j21) / determinant;
            boolean improved = false;
            for (int halving = 0; halving < 8 && !improved; halving++) {
                double[] next = {x[0] + dx0, x[1] + dx1};
                if (Math.abs(next[0]) <= maxDeltaV && Math.abs(next[1]) <= maxDeltaV) {
                    double[] fNext = errors(axis, next);
                    if (Math.hypot(fNext[0], fNext[1]) < Math.hypot(f[0], f[1])) {
                        x = next;
                        f = fNext;
                        improved = true;
                    }
                }
                dx0 /= 2;
                dx1 /= 2;
            }
            if (!improved) {
                break;
            }
        }
        return new double[] {x[0], x[1], acrossOnly};
    }

    /** {across error, over} after an in-plane burn x[0] and a normal burn x[1]. */
    private double[] errors(BurnMode axis, double[] x) {
        Miss miss = miss(burn(axis, x[0], x[1]));
        return new double[] {acrossError(miss), miss.over()};
    }

    private static boolean onTarget(double[] f) {
        return Math.abs(f[0]) < AIM_TOLERANCE && Math.abs(f[1]) < AIM_TOLERANCE;
    }

    private Result none() {
        return answer(BurnMode.PROGRADE, 0.0, 0.0);
    }

    private Result answer(BurnMode axis, double deltaV, double normalDeltaV) {
        return new Result(axis, deltaV, normalDeltaV, targetSide, Double.NaN, Double.NaN, Double.NaN, paths,
                forecastCenter != null);
    }

    /**
     * Brackets a sign change of an error, stepping out from a starting burn
     * both ways in doubling steps, then bisects.
     * @param error the error after a burn of x m/s along one direction
     * @param start the burn to start from
     * @param atStart the error there
     * @return the burn, or NaN if none within maxDeltaV of the start changes the sign
     */
    private double solve(java.util.function.DoubleUnaryOperator error, double start, double atStart) {
        double low = start;
        double high = Double.NaN;
        double lowError = atStart;
        for (double step = 0.5; step <= maxDeltaV && Double.isNaN(high); step *= 2) {
            for (double candidate : new double[] {start + step, start - step}) {
                if (Math.abs(candidate) > maxDeltaV) {
                    continue;
                }
                if (Math.signum(error.applyAsDouble(candidate)) != Math.signum(atStart)) {
                    high = candidate;
                    low = start + (candidate - start) / 2;
                    lowError = error.applyAsDouble(low);
                    if (Math.signum(lowError) != Math.signum(atStart)) {
                        low = start;
                        lowError = atStart;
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
            double e = error.applyAsDouble(mid);
            if (Math.abs(e) < AIM_TOLERANCE) {
                break;
            }
            if (Math.signum(e) == Math.signum(lowError)) {
                low = mid;
                lowError = e;
            } else {
                high = mid;
            }
        }
        return mid;
    }

    private double acrossError(Miss miss) {
        return miss.across() - targetSide * miss.targetAcross();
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
     * @return the instant velocity change of an in-plane burn plus a normal burn, measured against the body being orbited
     */
    private Vector3D burn(BurnMode axis, double inPlane, double normal) {
        CelestialBody reference = simulation.getReferenceBody(ship);
        return Spacecraft.burnDirection(axis, ship, reference).scale(inPlane)
                .add(Spacecraft.burnDirection(BurnMode.NORMAL, ship, reference).scale(normal));
    }

    /**
     * Predicts the path after an instant burn and measures its closest approach
     * on the B-plane: on the forecast when far away, otherwise with full gravity.
     */
    private Miss miss(Vector3D deltaV) {
        paths++;
        double now = simulation.getSimulationTime();
        Vector3D r;
        Vector3D v;
        double time;
        double speed;
        if (forecastCenter == null) {
            double duration = Double.isNaN(expectedArrival) ? 7 * 86400 : Math.max(86400, 1.5 * (expectedArrival - now));
            TrajectoryPredictor.Prediction prediction = TrajectoryPredictor.predict(simulation, ship,
                    Math.min(duration, 8 * 86400), TrajectoryPredictor.DEFAULT_MAX_STEPS, deltaV);
            r = prediction.getClosestApproachPosition(destination);
            v = prediction.getClosestApproachVelocity(destination);
            time = now + prediction.getClosestApproachTime(destination);
            speed = Double.NaN;
        } else {
            double lookAhead = Math.max(Math.min(30 * 86400, 2 * transferTime), 1.5 * (expectedArrival - now));
            if (forecast == null) {
                forecast = Ephemeris.of(simulation, forecastCenter, lookAhead + 2 * Ephemeris.MAX_SAMPLE_INTERVAL);
            }
            InterplanetaryTransfer.Approach approach = InterplanetaryTransfer.predictClosestApproach(forecast,
                    forecast.indexOf(destination), ship.getPosition(), ship.getVelocity().add(deltaV), now, lookAhead);
            r = approach.relativePosition();
            v = approach.relativeVelocity();
            time = approach.time();
            speed = approach.speed();
        }
        return onBPlane(r, v, time, speed);
    }

    /**
     * Measures a pass on the B-plane (see the class comment), from the ship's
     * position r and velocity v relative to the destination at closest approach.
     */
    private Miss onBPlane(Vector3D r, Vector3D v, double time, double speed) {
        double distance = r.magnitude();
        double mu = Constants.GRAVITATIONAL_CONSTANT * destination.getMass();
        double vInfinity2 = v.magnitudeSquared() - 2 * mu / distance;
        Vector3D h = r.cross(v);
        if (vInfinity2 > 0 && h.magnitudeSquared() > 0) {
            Vector3D e = r.scale(v.magnitudeSquared() - mu / distance).subtract(v.scale(r.dot(v))).scale(1 / mu);
            double eccentricity = e.magnitude();
            if (eccentricity > 1) {
                Vector3D hHat = h.normalize();
                Vector3D eHat = e.scale(1 / eccentricity);
                Vector3D incoming = eHat.scale(1 / eccentricity)
                        .add(hHat.cross(eHat).scale(Math.sqrt(1 - 1 / (eccentricity * eccentricity))));
                double vInfinity = Math.sqrt(vInfinity2);
                Vector3D b = incoming.cross(hHat).scale(h.magnitude() / vInfinity);
                double target = targetRadius * Math.sqrt(1 + 2 * mu / (targetRadius * vInfinity2));
                Miss miss = split(b, incoming, target, distance, time, speed);
                if (miss != null) {
                    return miss;
                }
            }
        }
        // not on a hyperbola round the destination: measure the closest point, across the velocity there
        Miss miss = v.magnitudeSquared() == 0 ? null : split(r, v.normalize(), targetRadius, distance, time, speed);
        return miss != null ? miss : new Miss(distance, 0, targetRadius, distance, time, speed);
    }

    /**
     * Splits a miss vector into across (along T = along x n) and over (along R = along x T).
     * @return null if the ship moves straight along the trip's normal, where there is no plane to measure in
     */
    private Miss split(Vector3D miss, Vector3D along, double targetAcross, double distance, double time, double speed) {
        Vector3D t = along.cross(tripNormal);
        if (t.magnitude() < 1e-9) {
            return null;
        }
        t = t.normalize();
        Vector3D up = along.cross(t);
        return new Miss(miss.dot(t), miss.dot(up), targetAcross, distance, time, speed);
    }
}
