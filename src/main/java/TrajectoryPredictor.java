import java.util.ArrayList;
import java.util.List;

/**
 * TrajectoryPredictor class
 * Predicts where the ship will coast by running copies of every body forward
 * with full N-body gravity and the engine off. The real simulation is not touched.
 *
 * The step size adapts to the situation: about 0.2% of the time it would take the
 * ship to cover its distance to the nearest body,
 *   dt = clamp(0.002 * min(distance / relative speed), MIN_STEP, MAX_STEP)
 * so steps are short during a close flyby and long out in empty space.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */

public final class TrajectoryPredictor {
    public static final double STEP_FRACTION = 0.002;
    public static final double MIN_STEP = 1.0;
    public static final double MAX_STEP = 120.0;
    public static final int DEFAULT_MAX_STEPS = 20_000;

    private TrajectoryPredictor() {
        // Prevent instantiation
    }

    /**
     * Result of a prediction. Path points are offsets from the reference body
     * at the same moment, so they line up with the ship's trail.
     */
    public static final class Prediction {
        private final CelestialBody referenceBody;
        private final List<Vector3D> path;
        private final List<CelestialBody> bodies;
        private final double[] closestApproach;
        private final double[] closestApproachTime;
        private final double[] closestApproachSide;
        private final Vector3D[] closestApproachPosition;
        private final Vector3D[] closestApproachVelocity;
        private final CelestialBody crashBody;
        private final double crashTime;

        private Prediction(CelestialBody referenceBody, List<Vector3D> path, List<CelestialBody> bodies,
                double[] closestApproach, double[] closestApproachTime, double[] closestApproachSide,
                Vector3D[] closestApproachPosition, Vector3D[] closestApproachVelocity, CelestialBody crashBody,
                double crashTime) {
            this.referenceBody = referenceBody;
            this.path = path;
            this.bodies = bodies;
            this.closestApproach = closestApproach;
            this.closestApproachTime = closestApproachTime;
            this.closestApproachSide = closestApproachSide;
            this.closestApproachPosition = closestApproachPosition;
            this.closestApproachVelocity = closestApproachVelocity;
            this.crashBody = crashBody;
            this.crashTime = crashTime;
        }

        public CelestialBody getReferenceBody() {
            return referenceBody;
        }

        public List<Vector3D> getPath() {
            return path;
        }

        /**
         * @return lowest predicted altitude above the body's surface, in meters
         */
        public double getClosestApproach(CelestialBody body) {
            return closestApproach[indexOf(body)];
        }

        /**
         * @return seconds from now until the closest approach to the body
         */
        public double getClosestApproachTime(CelestialBody body) {
            return closestApproachTime[indexOf(body)];
        }

        /**
         * Closest distance from the body's center, with a sign for which way the ship
         * swings around it: positive counterclockwise, negative clockwise. Unlike the
         * plain distance this changes smoothly as the aim moves across the body, which
         * makes it good for solving for a course correction.
         */
        public double getSignedClosestDistance(CelestialBody body) {
            int i = indexOf(body);
            return closestApproachSide[i] * (closestApproach[i] + body.getRadius());
        }

        /**
         * @return the ship's position relative to the body at its closest approach
         */
        public Vector3D getClosestApproachPosition(CelestialBody body) {
            return closestApproachPosition[indexOf(body)];
        }

        /**
         * @return the ship's velocity relative to the body at its closest approach
         */
        public Vector3D getClosestApproachVelocity(CelestialBody body) {
            return closestApproachVelocity[indexOf(body)];
        }

        /**
         * @return the body the ship is predicted to hit, or null
         */
        public CelestialBody getCrashBody() {
            return crashBody;
        }

        public double getCrashTime() {
            return crashTime;
        }

        private int indexOf(CelestialBody body) {
            int index = bodies.indexOf(body);
            if (index < 0) {
                throw new IllegalArgumentException("Body is not part of this prediction");
            }
            return index;
        }
    }

    /**
     * Predicts the first ship's path.
     */
    public static Prediction predict(Simulation simulation, double duration) {
        return predict(simulation, duration, DEFAULT_MAX_STEPS);
    }

    public static Prediction predict(Simulation simulation, double duration, int maxSteps) {
        return predict(simulation, duration, maxSteps, 0.0);
    }

    public static Prediction predict(Simulation simulation, double duration, int maxSteps, double progradeDeltaV) {
        if (simulation == null) {
            throw new IllegalArgumentException("Simulation cannot be null");
        }
        return predict(simulation, simulation.getShip(), duration, maxSteps, progradeDeltaV);
    }

    public static Prediction predict(Simulation simulation, Spacecraft ship, double duration) {
        return predict(simulation, ship, duration, DEFAULT_MAX_STEPS, 0.0);
    }

    /**
     * Predicts one ship's path as if it first made an instant burn of progradeDeltaV
     * (negative = retrograde), measured against its current reference body. The
     * other ships are left out: their gravity on this one is negligible.
     */
    public static Prediction predict(Simulation simulation, Spacecraft realShip, double duration, int maxSteps,
            double progradeDeltaV) {
        if (simulation == null) {
            throw new IllegalArgumentException("Simulation cannot be null");
        }
        if (realShip == null || !simulation.getShips().contains(realShip)) {
            throw new IllegalArgumentException("Ship is not part of this simulation");
        }
        Vector3D deltaV = new Vector3D(0, 0);
        if (progradeDeltaV != 0) {
            Vector3D relative = realShip.getVelocity().subtract(simulation.getReferenceBody(realShip).getVelocity());
            if (relative.magnitudeSquared() > 0) {
                deltaV = relative.normalize().scale(progradeDeltaV);
            }
        }
        return predict(simulation, realShip, duration, maxSteps, deltaV);
    }

    /**
     * Predicts one ship's path as if it first made an instant burn (a change of
     * velocity in any direction).
     */
    public static Prediction predict(Simulation simulation, Spacecraft realShip, double duration, int maxSteps,
            Vector3D deltaV) {
        if (deltaV == null) {
            throw new IllegalArgumentException("Delta-v cannot be null");
        }
        if (simulation == null) {
            throw new IllegalArgumentException("Simulation cannot be null");
        }
        if (realShip == null || !simulation.getShips().contains(realShip)) {
            throw new IllegalArgumentException("Ship is not part of this simulation");
        }
        if (duration <= 0 || Double.isNaN(duration)) {
            throw new IllegalArgumentException("Duration must be positive");
        }
        if (maxSteps <= 0) {
            throw new IllegalArgumentException("Max steps must be positive");
        }
        List<CelestialBody> originals = simulation.getCelestialBodies();
        CelestialBody realReference = simulation.getReferenceBody(realShip);
        int referenceIndex = originals.indexOf(realReference);

        // copies, so the real bodies don't move
        List<CelestialBody> copies = new ArrayList<>();
        for (CelestialBody body : originals) {
            copies.add(new CelestialBody(body.getName(), body.getMass(), body.getPosition(), body.getVelocity(), body.getRadius()));
        }
        Vector3D velocity = realShip.getVelocity().add(deltaV);
        Body ship = new Body(realShip.getName(), realShip.getMass(), realShip.getPosition(), velocity);
        List<Body> all = new ArrayList<>(copies);
        all.add(ship);
        CelestialBody reference = copies.get(referenceIndex);

        int n = copies.size();
        double[] closest = new double[n];
        double[] closestTime = new double[n];
        double[] closestSide = new double[n];
        Vector3D[] closestPosition = new Vector3D[n];
        Vector3D[] closestVelocity = new Vector3D[n];
        for (int i = 0; i < n; i++) {
            closest[i] = altitudeAbove(ship, copies.get(i));
            closestTime[i] = 0.0;
            closestSide[i] = sideOf(ship, copies.get(i));
            closestPosition[i] = ship.getPosition().subtract(copies.get(i).getPosition());
            closestVelocity[i] = ship.getVelocity().subtract(copies.get(i).getVelocity());
        }
        Trail path = new Trail(maxSteps + 1, Trail.DEFAULT_SPACING_FRACTION / 2);
        path.record(ship.getPosition().subtract(reference.getPosition()));

        Integrator integrator = new Integrator();
        double time = 0.0;
        CelestialBody crashed = null;
        double crashTime = Double.POSITIVE_INFINITY;
        for (int step = 0; step < maxSteps && time < duration; step++) {
            double dt = Math.min(stepSize(ship, copies), duration - time);
            integrator.stepAll(all, null, dt);
            time += dt;
            path.record(ship.getPosition().subtract(reference.getPosition()));
            for (int i = 0; i < n; i++) {
                double altitude = altitudeAbove(ship, copies.get(i));
                if (altitude < closest[i]) {
                    closest[i] = altitude;
                    closestTime[i] = time;
                    closestSide[i] = sideOf(ship, copies.get(i));
                    closestPosition[i] = ship.getPosition().subtract(copies.get(i).getPosition());
                    closestVelocity[i] = ship.getVelocity().subtract(copies.get(i).getVelocity());
                }
                if (altitude <= 0 && crashed == null) {
                    crashed = originals.get(i);
                    crashTime = time;
                }
            }
            if (crashed != null) {
                break;
            }
        }
        return new Prediction(originals.get(referenceIndex), path.getPoints(), originals, closest, closestTime,
                closestSide, closestPosition, closestVelocity, crashed, crashTime);
    }

    /**
     * Step size from the closest encounter: 0.2% of distance / relative speed, clamped.
     */
    static double stepSize(Body ship, List<CelestialBody> bodies) {
        double smallest = Double.POSITIVE_INFINITY;
        for (CelestialBody body : bodies) {
            double distance = ship.getPosition().distanceTo(body.getPosition());
            double speed = ship.getVelocity().subtract(body.getVelocity()).magnitude();
            if (speed > 0) {
                smallest = Math.min(smallest, distance / speed);
            }
        }
        return Math.max(MIN_STEP, Math.min(MAX_STEP, STEP_FRACTION * smallest));
    }

    private static double sideOf(Body ship, CelestialBody body) {
        Vector3D r = ship.getPosition().subtract(body.getPosition());
        Vector3D v = ship.getVelocity().subtract(body.getVelocity());
        return r.crossZ(v) >= 0 ? 1.0 : -1.0;
    }

    private static double altitudeAbove(Body ship, CelestialBody body) {
        return ship.getPosition().distanceTo(body.getPosition()) - body.getRadius();
    }
}
