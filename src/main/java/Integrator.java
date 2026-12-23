import java.util.List;
import java.util.Map;

/**
 * Integrator class
 * Performs numerical integration for updating body positions and velocities.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-11-23
 */

public class Integrator {

    public void step(Body body, Body ship, double dt) {
        step(body, ship, Vector3D.ZERO, dt);
    }

    public void step(Body body, Body ship, Vector3D thrust, double dt) {
        if (body == null || ship == null) {
            throw new IllegalArgumentException("Body and ship cannot be null");
        }
        if (thrust == null) {
            throw new IllegalArgumentException("Thrust cannot be null");
        }
        if (dt <= 0) {
            throw new IllegalArgumentException("Time step must be positive");
        }
        Vector3D oldAcceleration = Gravity.calculateAcceleration(body, ship).add(thrust);
        // velocity verlet
        // s_new = s_old + v_old * dt + 1/2 * a_old * dt^2
        Vector3D newPosition = ship.getPosition().add(ship.getVelocity().scale(dt)).add(oldAcceleration.scale(0.5 * dt * dt));
        ship.setPosition(newPosition);
        Vector3D newAcceleration = Gravity.calculateAcceleration(body, ship).add(thrust);
        Vector3D averageAcceleration = oldAcceleration.add(newAcceleration).scale(0.5);
        Vector3D newVelocity = ship.getVelocity().add(averageAcceleration.scale(dt));
        ship.setVelocity(newVelocity);
        ship.setAcceleration(newAcceleration);
    }

    /**
     * Advances every body together with velocity verlet, where each body is
     * pulled by every other body (N-body). All positions are updated before
     * any new accelerations are computed, so the forces stay symmetric.
     * Works on plain arrays and visits each pair once (Newton's third law),
     * so it stays fast with many bodies.
     * @param bodies every body in the system, each one moves
     * @param thrusts extra (non-gravity) acceleration per body, missing bodies get none; may be null
     * @param dt time step in seconds
     */
    public void stepAll(List<? extends Body> bodies, Map<? extends Body, Vector3D> thrusts, double dt) {
        if (bodies == null) {
            throw new IllegalArgumentException("Body list cannot be null");
        }
        if (dt <= 0) {
            throw new IllegalArgumentException("Time step must be positive");
        }
        int n = bodies.size();
        double[] x = new double[n];
        double[] y = new double[n];
        double[] z = new double[n];
        double[] vx = new double[n];
        double[] vy = new double[n];
        double[] vz = new double[n];
        double[] gm = new double[n];
        double[] extraX = new double[n];
        double[] extraY = new double[n];
        double[] extraZ = new double[n];
        for (int i = 0; i < n; i++) {
            Body body = bodies.get(i);
            if (body == null) {
                throw new IllegalArgumentException("Body list cannot contain null");
            }
            x[i] = body.getPosition().getX();
            y[i] = body.getPosition().getY();
            z[i] = body.getPosition().getZ();
            vx[i] = body.getVelocity().getX();
            vy[i] = body.getVelocity().getY();
            vz[i] = body.getVelocity().getZ();
            gm[i] = Constants.GRAVITATIONAL_CONSTANT * body.getMass();
            Vector3D thrust = thrusts == null ? null : thrusts.get(body);
            if (thrust != null) {
                extraX[i] = thrust.getX();
                extraY[i] = thrust.getY();
                extraZ[i] = thrust.getZ();
            }
        }

        // 1. old accelerations for every body
        double[] oldAx = new double[n];
        double[] oldAy = new double[n];
        double[] oldAz = new double[n];
        accelerations(x, y, z, gm, extraX, extraY, extraZ, oldAx, oldAy, oldAz);
        // 2. move every body: s_new = s_old + v_old * dt + 1/2 * a_old * dt^2
        double half = 0.5 * dt * dt;
        for (int i = 0; i < n; i++) {
            x[i] += vx[i] * dt + oldAx[i] * half;
            y[i] += vy[i] * dt + oldAy[i] * half;
            z[i] += vz[i] * dt + oldAz[i] * half;
        }
        // 3. new accelerations from the new positions
        double[] newAx = new double[n];
        double[] newAy = new double[n];
        double[] newAz = new double[n];
        accelerations(x, y, z, gm, extraX, extraY, extraZ, newAx, newAy, newAz);
        // 4. velocities from the average acceleration
        for (int i = 0; i < n; i++) {
            vx[i] += 0.5 * (oldAx[i] + newAx[i]) * dt;
            vy[i] += 0.5 * (oldAy[i] + newAy[i]) * dt;
            vz[i] += 0.5 * (oldAz[i] + newAz[i]) * dt;
            Body body = bodies.get(i);
            body.setPosition(new Vector3D(x[i], y[i], z[i]));
            body.setVelocity(new Vector3D(vx[i], vy[i], vz[i]));
            body.setAcceleration(new Vector3D(newAx[i], newAy[i], newAz[i]));
        }
    }

    /**
     * Ships take steps no longer than this fraction of the time scale of their
     * closest encounter: min over bodies of sqrt(d^3 / GM) and d / relative speed.
     * In low Earth orbit that is about 9 s (600 steps an orbit); out between
     * the planets it is days, so a ship there just takes the planets' step.
     */
    public static final double SHIP_STEP_FRACTION = 0.01;
    public static final double MIN_SHIP_STEP = 1e-3;

    /**
     * Advances the planets and moons together with stepAll (they pull on each
     * other), then each ship as a test particle: it is pulled by every body but
     * pulls on none (a 1,000 kg ship's pull on a planet is below what a double
     * can even hold next to the Sun's). Because the ships don't feed back, each
     * one can split the step into as many shorter velocity verlet steps as its
     * orbit needs, with the bodies' positions in between taken from cubic
     * Hermite interpolation of their positions and velocities at both ends.
     * A ship that comes within a body's radius stops there, resting inside the
     * body (where it is at the end of the step) so the crash is seen.
     * @param bodies the planets and moons
     * @param radii radius of each body, for crashes
     * @param ships the ships to move
     * @param thrusts each ship's engine acceleration (held for the whole step), missing ships get none; may be null
     * @return for each ship, the index of the body it hit, or -1
     */
    public int[] stepSystem(List<? extends Body> bodies, double[] radii, List<? extends Body> ships,
            Map<? extends Body, Vector3D> thrusts, double dt) {
        if (bodies == null || ships == null || radii == null || radii.length != bodies.size()) {
            throw new IllegalArgumentException("Bodies, radii and ships must be given, one radius per body");
        }
        if (dt <= 0) {
            throw new IllegalArgumentException("Time step must be positive");
        }
        int n = bodies.size();
        double[] x0 = new double[n];
        double[] y0 = new double[n];
        double[] z0 = new double[n];
        double[] vx0 = new double[n];
        double[] vy0 = new double[n];
        double[] vz0 = new double[n];
        double[] gm = new double[n];
        for (int i = 0; i < n; i++) {
            Body body = bodies.get(i);
            x0[i] = body.getPosition().getX();
            y0[i] = body.getPosition().getY();
            z0[i] = body.getPosition().getZ();
            vx0[i] = body.getVelocity().getX();
            vy0[i] = body.getVelocity().getY();
            vz0[i] = body.getVelocity().getZ();
            gm[i] = Constants.GRAVITATIONAL_CONSTANT * body.getMass();
        }
        stepAll(bodies, null, dt);
        BodyPaths paths = new BodyPaths(x0, y0, z0, vx0, vy0, vz0, bodies, gm, radii, dt);
        int[] hits = new int[ships.size()];
        for (int k = 0; k < ships.size(); k++) {
            Body ship = ships.get(k);
            Vector3D thrust = thrusts == null ? null : thrusts.get(ship);
            hits[k] = paths.moveShip(ship, thrust == null ? Vector3D.ZERO : thrust);
        }
        return hits;
    }

    /**
     * Where every body is during one step, for moving ships through it.
     */
    private static final class BodyPaths {
        private final int n;
        private final double[] x0, y0, z0, vx0, vy0, vz0, x1, y1, z1, vx1, vy1, vz1, gm, radii;
        private final double dt;
        // filled by acceleration(): positions at the time asked for, and the ship's step size there
        private final double[] px, py, pz;
        private double ax, ay, az, nextStep;
        private int hit;

        BodyPaths(double[] x0, double[] y0, double[] z0, double[] vx0, double[] vy0, double[] vz0,
                List<? extends Body> moved, double[] gm, double[] radii, double dt) {
            this.n = x0.length;
            this.x0 = x0;
            this.y0 = y0;
            this.z0 = z0;
            this.vx0 = vx0;
            this.vy0 = vy0;
            this.vz0 = vz0;
            this.x1 = new double[n];
            this.y1 = new double[n];
            this.z1 = new double[n];
            this.vx1 = new double[n];
            this.vy1 = new double[n];
            this.vz1 = new double[n];
            for (int i = 0; i < n; i++) {
                Body body = moved.get(i);
                x1[i] = body.getPosition().getX();
                y1[i] = body.getPosition().getY();
                z1[i] = body.getPosition().getZ();
                vx1[i] = body.getVelocity().getX();
                vy1[i] = body.getVelocity().getY();
                vz1[i] = body.getVelocity().getZ();
            }
            this.gm = gm;
            this.radii = radii;
            this.dt = dt;
            this.px = new double[n];
            this.py = new double[n];
            this.pz = new double[n];
        }

        /**
         * Gravity on a ship at (x, y, z) moving at (vx, vy, vz), time t into the step.
         * Sets ax, ay, az, the step size there and hit (a body the ship is inside, or -1).
         */
        void acceleration(double t, double x, double y, double z, double vx, double vy, double vz, Vector3D thrust) {
            // cubic Hermite basis
            double s = t / dt;
            double s2 = s * s;
            double s3 = s2 * s;
            double h00 = 2 * s3 - 3 * s2 + 1;
            double h10 = (s3 - 2 * s2 + s) * dt;
            double h01 = -2 * s3 + 3 * s2;
            double h11 = (s3 - s2) * dt;
            ax = thrust.getX();
            ay = thrust.getY();
            az = thrust.getZ();
            hit = -1;
            double shortest = Double.POSITIVE_INFINITY;
            for (int i = 0; i < n; i++) {
                px[i] = h00 * x0[i] + h10 * vx0[i] + h01 * x1[i] + h11 * vx1[i];
                py[i] = h00 * y0[i] + h10 * vy0[i] + h01 * y1[i] + h11 * vy1[i];
                pz[i] = h00 * z0[i] + h10 * vz0[i] + h01 * z1[i] + h11 * vz1[i];
                double dx = px[i] - x;
                double dy = py[i] - y;
                double dz = pz[i] - z;
                double d2 = dx * dx + dy * dy + dz * dz;
                double d = Math.sqrt(d2);
                if (d <= radii[i]) {
                    hit = i;
                }
                if (d2 == 0 || gm[i] == 0) {
                    continue;
                }
                double inverseCube = 1.0 / (d2 * d);
                ax += gm[i] * inverseCube * dx;
                ay += gm[i] * inverseCube * dy;
                az += gm[i] * inverseCube * dz;
                // time scales of this encounter, squared: d^3 / GM and (d / v)^2
                double rvx = vx - vx0[i];
                double rvy = vy - vy0[i];
                double rvz = vz - vz0[i];
                double relativeSpeed2 = rvx * rvx + rvy * rvy + rvz * rvz;
                shortest = Math.min(shortest, d2 * d / gm[i]);
                if (relativeSpeed2 > 0) {
                    shortest = Math.min(shortest, d2 / relativeSpeed2);
                }
            }
            nextStep = Math.max(MIN_SHIP_STEP, SHIP_STEP_FRACTION * Math.sqrt(shortest));
        }

        int moveShip(Body ship, Vector3D thrust) {
            double x = ship.getPosition().getX();
            double y = ship.getPosition().getY();
            double z = ship.getPosition().getZ();
            double vx = ship.getVelocity().getX();
            double vy = ship.getVelocity().getY();
            double vz = ship.getVelocity().getZ();
            double t = 0;
            acceleration(0, x, y, z, vx, vy, vz, thrust);
            double oldAx = ax;
            double oldAy = ay;
            double oldAz = az;
            int crashed = hit;
            while (crashed < 0 && t < dt) {
                double h = Math.min(nextStep, dt - t);
                if (dt - t - h < MIN_SHIP_STEP) {
                    // don't leave a sliver at the end
                    h = dt - t;
                }
                x += vx * h + 0.5 * oldAx * h * h;
                y += vy * h + 0.5 * oldAy * h * h;
                z += vz * h + 0.5 * oldAz * h * h;
                t = h == dt - t ? dt : t + h;
                acceleration(t, x, y, z, vx, vy, vz, thrust);
                vx += 0.5 * (oldAx + ax) * h;
                vy += 0.5 * (oldAy + ay) * h;
                vz += 0.5 * (oldAz + az) * h;
                oldAx = ax;
                oldAy = ay;
                oldAz = az;
                crashed = hit;
            }
            if (crashed >= 0 && t < dt) {
                // carry the wreck along with the body to the end of the step
                x += x1[crashed] - px[crashed];
                y += y1[crashed] - py[crashed];
                z += z1[crashed] - pz[crashed];
            }
            ship.setPosition(new Vector3D(x, y, z));
            ship.setVelocity(new Vector3D(vx, vy, vz));
            ship.setAcceleration(new Vector3D(oldAx, oldAy, oldAz));
            return crashed;
        }
    }

    /**
     * Gravity on every body from every other (a = G M / d^2 toward the source),
     * plus the extra acceleration. Each pair is worked out once and applied to both.
     */
    static void accelerations(double[] x, double[] y, double[] z, double[] gm, double[] extraX, double[] extraY,
            double[] extraZ, double[] ax, double[] ay, double[] az) {
        int n = x.length;
        for (int i = 0; i < n; i++) {
            ax[i] = extraX[i];
            ay[i] = extraY[i];
            az[i] = extraZ[i];
        }
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                double dx = x[j] - x[i];
                double dy = y[j] - y[i];
                double dz = z[j] - z[i];
                double distanceSquared = dx * dx + dy * dy + dz * dz;
                if (distanceSquared == 0) {
                    throw new IllegalArgumentException("Source and target cannot occupy the same position");
                }
                double inverseCube = 1.0 / (distanceSquared * Math.sqrt(distanceSquared));
                ax[i] += gm[j] * inverseCube * dx;
                ay[i] += gm[j] * inverseCube * dy;
                az[i] += gm[j] * inverseCube * dz;
                ax[j] -= gm[i] * inverseCube * dx;
                ay[j] -= gm[i] * inverseCube * dy;
                az[j] -= gm[i] * inverseCube * dz;
            }
        }
    }

}
