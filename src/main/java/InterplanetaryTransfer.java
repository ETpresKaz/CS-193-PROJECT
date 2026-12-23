import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * InterplanetaryTransfer class
 * Plans Hohmann-style transfers between two bodies that orbit the same body:
 * two planets of the Sun (Earth to Mars), or two moons of a planet (Io to
 * Europa). It works on their real (elliptical) orbits rather than the circles
 * of the textbook version, using the Ephemeris forecast of where they will be.
 * Below, "Sun" means whatever the two orbit.
 *
 * Launch window. For a departure time t the ship leaves planet A along A's
 * direction of motion around the Sun (forwards to go out, backwards to go in),
 * so the transfer just touches A's orbit there. Its speed is chosen so the far
 * side of the transfer orbit (the aphelion going out, the perihelion going in)
 * reaches the target's distance from the Sun at the moment the ship gets there.
 * For each t this is a two-body (Kepler) orbit around the Sun:
 *
 *   energy  e = v^2 / 2 - mu / r,  a = -mu / (2 e)
 *   eccentricity vector  e = ((v^2 - mu / r) r - (r . v) v) / mu
 *   aphelion a (1 + e), perihelion a (1 - e), time from Kepler's equation
 *
 * The window is the departure time at which the target is exactly at that far
 * point when the ship arrives. The angle between them is followed forward in
 * time until it crosses zero, then the crossing is found by bisection.
 *
 * The window is found in the plane of the first body's orbit: every position
 * and velocity is turned into coordinates (x, y) in that plane and z out of
 * it, and only x and y are used. For two moons in their planet's equator that
 * is exact; between planets a few degrees apart the course corrections take
 * out what is left.
 *
 * Course corrections. predictClosestApproach runs the ship's path forward
 * through the forecast, with its step size set by its closest encounter, and
 * reports the closest approach to the target.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */

public final class InterplanetaryTransfer {
    private static final double TWO_PI = 2 * Math.PI;
    // a window counts as "now" from 10 minutes before until 10 minutes after
    public static final double WINDOW_GRACE = 600;
    private static final int SCAN_STEPS = 720;
    private static final double PREDICT_STEP_FRACTION = 0.003;
    private static final double PREDICT_MIN_STEP = 1.0;
    private static final int S = Ephemeris.STATE_SIZE;

    /**
     * A plane to measure in: x along e1, y along e2, z along the normal n.
     */
    private record Plane(Vector3D e1, Vector3D e2, Vector3D n) {

        /** The plane of a body's orbit around its parent, x as near to +x as it can be. */
        static Plane ofOrbit(Vector3D r, Vector3D v) {
            Vector3D n = r.cross(v).normalize();
            Vector3D e1 = Vector3D.UNIT_X.projectOntoPlane(n);
            if (e1.magnitude() < 1e-6) {
                e1 = Vector3D.UNIT_Y.projectOntoPlane(n);
            }
            e1 = e1.normalize();
            return new Plane(e1, n.cross(e1), n);
        }

        /** Rewrites every entry of a forecast state array in this plane's coordinates. */
        void apply(double[] state) {
            for (int k = 0; k < state.length; k += 3) {
                double x = state[k];
                double y = state[k + 1];
                double z = state[k + 2];
                state[k] = e1.getX() * x + e1.getY() * y + e1.getZ() * z;
                state[k + 1] = e2.getX() * x + e2.getY() * y + e2.getZ() * z;
                state[k + 2] = n.getX() * x + n.getY() * y + n.getZ() * z;
            }
        }
    }

    /** The forecast at a time, in the plane's coordinates. */
    private static void stateAt(Ephemeris ephemeris, Plane plane, double time, double[] state) {
        ephemeris.stateAt(time, state);
        plane.apply(state);
    }

    private static final Map<Simulation, Map<String, Window>> CACHE = new WeakHashMap<>();

    private InterplanetaryTransfer() {
        // Prevent instantiation
    }

    /**
     * A launch window from one planet to another.
     * @param departureTime simulation time to leave the first planet
     * @param vInfinityOut speed relative to the first planet once free of it, m/s
     * @param outward true when going out to a planet farther from the star
     * @param transferTime seconds from leaving until reaching the target
     * @param vInfinityIn speed relative to the target on arrival, m/s
     * @param currentPhase how far the target leads the first planet now, radians
     * @param requiredPhase how far it leads at departure, radians
     * @param synodicPeriod seconds between windows
     */
    public record Window(double departureTime, double vInfinityOut, boolean outward, double transferTime,
            double vInfinityIn, double currentPhase, double requiredPhase, double synodicPeriod) {

        public double arrivalTime() {
            return departureTime + transferTime;
        }
    }

    /**
     * Closest approach of a predicted path to a body.
     * @param signedDistance distance from the body's center, positive if the ship passes counterclockwise round it
     * @param time simulation time of the closest approach
     * @param hit true if the path runs into the body
     * @param speed speed relative to the body at the closest approach, m/s
     * @param relativePosition the ship's position relative to the body at the closest approach
     * @param relativeVelocity the ship's velocity relative to the body at the closest approach
     */
    public record Approach(double signedDistance, double time, boolean hit, double speed, Vector3D relativePosition,
            Vector3D relativeVelocity) { }

    /**
     * Whether both bodies orbit the same body, which is what this plans.
     */
    public static boolean handles(Simulation simulation, CelestialBody from, CelestialBody target) {
        CelestialBody parent = simulation.getParent(from);
        return from != target && parent != null && simulation.getParent(target) == parent;
    }

    /**
     * The next launch window from one planet to another (or the one happening right
     * now). Planets don't depend on ships, so the answer is kept until the window passes.
     * @return the window, or null if there is none in the next 250 years
     */
    public static Window findWindow(Simulation simulation, CelestialBody from, CelestialBody target) {
        if (simulation == null || from == null || target == null) {
            throw new IllegalArgumentException("Simulation and bodies cannot be null");
        }
        if (!handles(simulation, from, target)) {
            throw new IllegalArgumentException("Both bodies must orbit the same body");
        }
        double now = simulation.getSimulationTime();
        String key = from.getName() + "->" + target.getName();
        Map<String, Window> windows = CACHE.computeIfAbsent(simulation, s -> new HashMap<>());
        Window cached = windows.get(key);
        if (cached != null && now <= cached.departureTime() + WINDOW_GRACE) {
            return cached;
        }
        Window window = solveWindow(simulation, from, target);
        if (window == null) {
            windows.remove(key);
        } else {
            windows.put(key, window);
        }
        return window;
    }

    private static Window solveWindow(Simulation simulation, CelestialBody from, CelestialBody target) {
        CelestialBody sun = simulation.getParent(from);
        double mu = Constants.GRAVITATIONAL_CONSTANT * sun.getMass();
        Vector3D fromR = from.getPosition().subtract(sun.getPosition());
        Vector3D fromV = from.getVelocity().subtract(sun.getVelocity());
        Vector3D targetR = target.getPosition().subtract(sun.getPosition());
        Vector3D targetV = target.getVelocity().subtract(sun.getVelocity());
        // measured round the first body's orbit normal, so it always goes the positive way
        Plane plane = Plane.ofOrbit(fromR, fromV);
        double sense = 1.0;
        double fromRate = fromR.cross(fromV).magnitude() / fromR.magnitudeSquared();
        double targetRate = targetR.cross(targetV).dot(plane.n()) / targetR.magnitudeSquared();
        double closing = Math.abs(targetRate - fromRate);
        if (closing == 0) {
            return null;
        }
        double synodic = TWO_PI / closing;
        double r1 = fromR.magnitude();
        double r2 = targetR.magnitude();
        double a = (r1 + r2) / 2;
        double hohmannTime = Math.PI * Math.sqrt(a * a * a / mu);
        double scanSpan = 1.1 * synodic;
        double duration = scanSpan + 2 * hohmannTime + Math.min(30 * 86400, hohmannTime);
        if (duration > Ephemeris.MAX_DURATION) {
            return null;
        }
        boolean outward = r2 > r1;
        double now = simulation.getSimulationTime();
        Ephemeris ephemeris = Ephemeris.of(simulation, sun, duration);
        int sunIndex = 0;
        int fromIndex = ephemeris.indexOf(from);
        int targetIndex = ephemeris.indexOf(target);
        double[] state = new double[ephemeris.size() * S];

        double step = scanSpan / SCAN_STEPS;
        double previousTime = now;
        Shot previous = shoot(ephemeris, plane, state, sunIndex, fromIndex, targetIndex, now, outward, mu);
        for (int i = 1; i <= SCAN_STEPS; i++) {
            double time = now + i * step;
            Shot shot = shoot(ephemeris, plane, state, sunIndex, fromIndex, targetIndex, time, outward, mu);
            if (previous != null && shot != null && Math.signum(previous.phaseError) != Math.signum(shot.phaseError)
                    && Math.abs(previous.phaseError - shot.phaseError) < Math.PI) {
                // a real crossing (not the jump from +180 to -180 degrees): bisect it
                double low = previousTime;
                double high = time;
                double lowError = previous.phaseError;
                for (int k = 0; k < 50; k++) {
                    double mid = (low + high) / 2;
                    Shot midShot = shoot(ephemeris, plane, state, sunIndex, fromIndex, targetIndex, mid, outward, mu);
                    if (midShot == null) {
                        break;
                    }
                    if (Math.signum(midShot.phaseError) == Math.signum(lowError)) {
                        low = mid;
                        lowError = midShot.phaseError;
                    } else {
                        high = mid;
                    }
                }
                double departure = (low + high) / 2;
                Shot best = shoot(ephemeris, plane, state, sunIndex, fromIndex, targetIndex, departure, outward, mu);
                if (best == null) {
                    best = shot;
                    departure = time;
                }
                double currentPhase = phase(ephemeris, plane, state, sunIndex, fromIndex, targetIndex, now, sense);
                double requiredPhase = phase(ephemeris, plane, state, sunIndex, fromIndex, targetIndex, departure, sense);
                return new Window(departure, best.vInfinityOut, outward, best.arrivalTime - departure,
                        best.vInfinityIn, currentPhase, requiredPhase, synodic);
            }
            previous = shot;
            previousTime = time;
        }
        return null;
    }

    /**
     * One trial departure: the transfer orbit and how far the target is from where the ship arrives.
     */
    private static final class Shot {
        private double phaseError;
        private double arrivalTime;
        private double vInfinityOut;
        private double vInfinityIn;
    }

    private static Shot shoot(Ephemeris ephemeris, Plane plane, double[] state, int sun, int from, int target, double time,
            boolean outward, double mu) {
        stateAt(ephemeris, plane, time, state);
        double rx = state[from * S] - state[sun * S];
        double ry = state[from * S + 1] - state[sun * S + 1];
        double bvx = state[from * S + 3] - state[sun * S + 3];
        double bvy = state[from * S + 4] - state[sun * S + 4];
        double r = Math.hypot(rx, ry);
        double planetSpeed = Math.hypot(bvx, bvy);
        double dx = bvx / planetSpeed;
        double dy = bvy / planetSpeed;
        double targetDistance = distance(state, sun, target);
        Shot shot = new Shot();
        double speed = Double.NaN;
        for (int iteration = 0; iteration < 4; iteration++) {
            speed = solveSpeed(rx, ry, dx, dy, mu, targetDistance, outward, planetSpeed);
            if (Double.isNaN(speed)) {
                return null;
            }
            double toApsis = timeToApsis(rx, ry, dx * speed, dy * speed, mu, outward);
            shot.arrivalTime = time + toApsis;
            if (shot.arrivalTime > ephemeris.getEndTime()) {
                return null;
            }
            stateAt(ephemeris, plane, shot.arrivalTime, state);
            targetDistance = distance(state, sun, target);
            stateAt(ephemeris, plane, time, state);
        }
        double vx = dx * speed;
        double vy = dy * speed;
        double h = rx * vy - ry * vx;
        double v2 = speed * speed;
        double rv = rx * vx + ry * vy;
        double ex = ((v2 - mu / r) * rx - rv * vx) / mu;
        double ey = ((v2 - mu / r) * ry - rv * vy) / mu;
        double e = Math.hypot(ex, ey);
        if (e < 1e-12) {
            return null;
        }
        // the far point: aphelion (opposite the eccentricity vector) going out, perihelion going in
        double ux = outward ? -ex / e : ex / e;
        double uy = outward ? -ey / e : ey / e;
        shot.vInfinityOut = Math.abs(speed - planetSpeed);

        stateAt(ephemeris, plane, shot.arrivalTime, state);
        double tx = state[target * S] - state[sun * S];
        double ty = state[target * S + 1] - state[sun * S + 1];
        double sense = Math.signum(h);
        shot.phaseError = sense * Math.atan2(ux * ty - uy * tx, ux * tx + uy * ty);
        // at the far point the ship moves at |h| / R, at right angles to the Sun
        double R = Math.hypot(tx, ty);
        double arriveSpeed = Math.abs(h) / R;
        double svx = -uy * sense * arriveSpeed;
        double svy = ux * sense * arriveSpeed;
        double tvx = state[target * S + 3] - state[sun * S + 3];
        double tvy = state[target * S + 4] - state[sun * S + 4];
        shot.vInfinityIn = Math.hypot(svx - tvx, svy - tvy);
        return shot;
    }

    /**
     * Speed along (dx, dy) at r whose far point (aphelion going out, perihelion going in)
     * is at the given distance from the Sun. The far point moves out steadily as the
     * speed goes up, so bisection finds it.
     * @return the speed, or NaN if none works
     */
    static double solveSpeed(double rx, double ry, double dx, double dy, double mu, double distance, boolean outward,
            double planetSpeed) {
        double r = Math.hypot(rx, ry);
        double escape = Math.sqrt(2 * mu / r);
        double low = outward ? 0.5 * planetSpeed : 1e-3 * planetSpeed;
        double high = outward ? escape * (1 - 1e-12) : Math.min(escape * (1 - 1e-12), 1.5 * planetSpeed);
        if (farPoint(rx, ry, dx * low, dy * low, mu, outward) > distance
                || farPoint(rx, ry, dx * high, dy * high, mu, outward) < distance) {
            return Double.NaN;
        }
        for (int i = 0; i < 100; i++) {
            double mid = (low + high) / 2;
            if (farPoint(rx, ry, dx * mid, dy * mid, mu, outward) < distance) {
                low = mid;
            } else {
                high = mid;
            }
        }
        return (low + high) / 2;
    }

    private static double farPoint(double rx, double ry, double vx, double vy, double mu, boolean outward) {
        double r = Math.hypot(rx, ry);
        double energy = (vx * vx + vy * vy) / 2 - mu / r;
        double a = -mu / (2 * energy);
        double h = rx * vy - ry * vx;
        double e = Math.sqrt(Math.max(0, 1 + 2 * energy * h * h / (mu * mu)));
        return outward ? a * (1 + e) : a * (1 - e);
    }

    /**
     * Seconds from (r, v) to aphelion (outward) or perihelion, from Kepler's equation M = E - e sin E.
     */
    static double timeToApsis(double rx, double ry, double vx, double vy, double mu, boolean outward) {
        double r = Math.hypot(rx, ry);
        double energy = (vx * vx + vy * vy) / 2 - mu / r;
        double a = -mu / (2 * energy);
        double h = rx * vy - ry * vx;
        double e = Math.sqrt(Math.max(0, 1 + 2 * energy * h * h / (mu * mu)));
        double n = Math.sqrt(mu / (a * a * a));
        double cosE = (1 - r / a) / e;
        double sinE = (rx * vx + ry * vy) / (e * Math.sqrt(mu * a));
        double eccentricAnomaly = Math.atan2(sinE, cosE);
        double meanAnomaly = eccentricAnomaly - e * Math.sin(eccentricAnomaly);
        if (outward) {
            return (Math.PI - meanAnomaly) / n;
        }
        double toPerihelion = -meanAnomaly;
        if (toPerihelion < 0) {
            toPerihelion += TWO_PI;
        }
        return toPerihelion / n;
    }

    private static double distance(double[] state, int a, int b) {
        double dx = state[b * S] - state[a * S];
        double dy = state[b * S + 1] - state[a * S + 1];
        double dz = state[b * S + 2] - state[a * S + 2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * @return how far the target leads the first planet at a time, 0 to 2 pi, measured the way they go round
     */
    private static double phase(Ephemeris ephemeris, Plane plane, double[] state, int sun, int from, int target, double time,
            double sense) {
        stateAt(ephemeris, plane, time, state);
        double fx = state[from * S] - state[sun * S];
        double fy = state[from * S + 1] - state[sun * S + 1];
        double tx = state[target * S] - state[sun * S];
        double ty = state[target * S + 1] - state[sun * S + 1];
        double angle = sense * Math.atan2(fx * ty - fy * tx, fx * tx + fy * ty);
        return angle < 0 ? angle + TWO_PI : angle;
    }

    /**
     * Runs a ship's path forward through the forecast (engine off) and finds its
     * closest approach to one entry. Steps are short near any planet and long
     * out in space. Stops early if the path runs into a planet.
     * @param target the entry to measure against (a planet stands for itself and its moons)
     * @param startTime simulation time the position and velocity are for (inside the forecast)
     * @param duration seconds to look ahead
     */
    public static Approach predictClosestApproach(Ephemeris ephemeris, int target, Vector3D position, Vector3D velocity,
            double startTime, double duration) {
        if (ephemeris == null || position == null || velocity == null) {
            throw new IllegalArgumentException("Ephemeris, position and velocity cannot be null");
        }
        if (target < 0 || target >= ephemeris.size()) {
            throw new IllegalArgumentException("Target is not in the forecast");
        }
        double endTime = Math.min(startTime + duration, ephemeris.getEndTime());
        int n = ephemeris.size();
        double[] state = new double[n * S];
        double x = position.getX();
        double y = position.getY();
        double z = position.getZ();
        double vx = velocity.getX();
        double vy = velocity.getY();
        double vz = velocity.getZ();
        double time = startTime;
        double[] acceleration = new double[4];
        boolean hit = accelerate(ephemeris, state, time, x, y, z, vx, vy, vz, acceleration);
        double best = Double.POSITIVE_INFINITY;
        double bestTime = time;
        double bestSide = 1;
        double bestSpeed = 0;
        Vector3D bestR = position.subtract(new Vector3D(state[target * S], state[target * S + 1], state[target * S + 2]));
        Vector3D bestV = velocity.subtract(new Vector3D(state[target * S + 3], state[target * S + 4], state[target * S + 5]));
        while (!hit && time < endTime) {
            double h = Math.min(acceleration[3], endTime - time);
            double ax = acceleration[0];
            double ay = acceleration[1];
            double az = acceleration[2];
            x += vx * h + 0.5 * ax * h * h;
            y += vy * h + 0.5 * ay * h * h;
            z += vz * h + 0.5 * az * h * h;
            time += h;
            hit = accelerate(ephemeris, state, time, x, y, z, vx, vy, vz, acceleration);
            vx += 0.5 * (ax + acceleration[0]) * h;
            vy += 0.5 * (ay + acceleration[1]) * h;
            vz += 0.5 * (az + acceleration[2]) * h;
            double rx = x - state[target * S];
            double ry = y - state[target * S + 1];
            double rz = z - state[target * S + 2];
            double d = Math.sqrt(rx * rx + ry * ry + rz * rz);
            if (d < best) {
                best = d;
                bestTime = time;
                double rvx = vx - state[target * S + 3];
                double rvy = vy - state[target * S + 4];
                double rvz = vz - state[target * S + 5];
                // which way round the target, seen from +z (the z part of r x v)
                bestSide = rx * rvy - ry * rvx >= 0 ? 1 : -1;
                bestSpeed = Math.sqrt(rvx * rvx + rvy * rvy + rvz * rvz);
                bestR = new Vector3D(rx, ry, rz);
                bestV = new Vector3D(rvx, rvy, rvz);
            }
        }
        return new Approach(bestSide * best, bestTime, hit, bestSpeed, bestR, bestV);
    }

    /**
     * Gravity from every entry at a time, and the next step size.
     * @param out ax, ay, az, step
     * @return true if the point is inside an entry's main body
     */
    private static boolean accelerate(Ephemeris ephemeris, double[] state, double time, double x, double y,
            double z, double vx, double vy, double vz, double[] out) {
        ephemeris.stateAt(time, state);
        double ax = 0;
        double ay = 0;
        double az = 0;
        double shortest = Double.POSITIVE_INFINITY;
        boolean inside = false;
        for (int i = 0; i < ephemeris.size(); i++) {
            double dx = state[i * S] - x;
            double dy = state[i * S + 1] - y;
            double dz = state[i * S + 2] - z;
            double d2 = dx * dx + dy * dy + dz * dz;
            double d = Math.sqrt(d2);
            if (d <= ephemeris.getRadius(i)) {
                inside = true;
            }
            double gm = ephemeris.getGm(i);
            ax += gm * dx / (d2 * d);
            ay += gm * dy / (d2 * d);
            az += gm * dz / (d2 * d);
            double rvx = vx - state[i * S + 3];
            double rvy = vy - state[i * S + 4];
            double rvz = vz - state[i * S + 5];
            shortest = Math.min(shortest, d2 * d / gm);
            double speed2 = rvx * rvx + rvy * rvy + rvz * rvz;
            if (speed2 > 0) {
                shortest = Math.min(shortest, d2 / speed2);
            }
        }
        out[0] = ax;
        out[1] = ay;
        out[2] = az;
        out[3] = Math.max(PREDICT_MIN_STEP, Math.min(ephemeris.getSampleInterval(), PREDICT_STEP_FRACTION * Math.sqrt(shortest)));
        return inside;
    }
}
