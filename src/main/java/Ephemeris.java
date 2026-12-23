import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ephemeris class
 * A forecast of where a body and everything orbiting it will be, for planning
 * trips between them: the Sun and planets (trips of months or years), or a
 * planet and its moons (trips of hours or days). Each orbiting body is merged
 * with its own moons into one body at their shared center of mass
 * (barycenter) with their total mass, which is how they pull on anything far
 * away. The center's own parents (the Sun, for Jupiter's moons) are added as
 * single bodies, so the whole system still swings round them. These are run
 * forward with N-body gravity and saved once per sample interval: a day, or a
 * hundredth of the fastest orbit if that is shorter (about 25 minutes for Io).
 *
 * The forecast has to stay accurate for years, so it uses Yoshida's 4th-order
 * symplectic integrator instead of velocity verlet: three verlet-like
 * substeps with weights w1, w0, w1, where
 *
 *   w1 = 1 / (2 - 2^(1/3)),  w0 = -2^(1/3) / (2 - 2^(1/3))
 *
 * (w0 is a step backwards). The leftover errors cancel to 4th order, so
 * halving the step cuts the error 16 times instead of 4. Over 100 days Mercury
 * stays within a few km of the full simulation.
 *
 * Between samples, positions and velocities come from cubic Hermite
 * interpolation, which uses both the positions and the velocities at the two
 * samples on either side. For Mercury, the fastest planet, that is off by a few
 * km at most.
 *
 * Planets don't depend on ships, so one forecast serves any number of
 * predicted ship paths.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */

public final class Ephemeris {
    public static final double MAX_SAMPLE_INTERVAL = 86400.0;
    private static final double SAMPLES_PER_ORBIT = 100;
    private static final int MAX_SAMPLES = 2_000_000;
    // steps per sample: Mercury gets about 1,400 steps an orbit
    private static final int STEPS_PER_SAMPLE = 16;
    private static final double W1 = 1.0 / (2.0 - Math.cbrt(2.0));
    private static final double W0 = -Math.cbrt(2.0) / (2.0 - Math.cbrt(2.0));
    // drift (position) and kick (velocity) weights of one Yoshida step
    private static final double[] DRIFT = {W1 / 2, (W0 + W1) / 2, (W0 + W1) / 2, W1 / 2};
    private static final double[] KICK = {W1, W0, W1};
    // keeps memory in check: 250 years of 9 bodies is about 40 MB
    public static final double MAX_DURATION = 250 * 365.25 * 86400.0;

    private final List<CelestialBody> bodies;
    private final double[] gm;
    private final double[] radii;
    private final double startTime;
    private final double sampleInterval;
    private final int samples;
    // per sample, per body: x, y, z, vx, vy, vz
    private final double[] data;

    /**
     * Numbers per entry in a state array: x, y, z, vx, vy, vz. Entry i's
     * position starts at i * STATE_SIZE and its velocity at i * STATE_SIZE + 3.
     */
    public static final int STATE_SIZE = 6;

    private Ephemeris(List<CelestialBody> bodies, double[] gm, double[] radii, double startTime, double sampleInterval,
            int samples, double[] data) {
        this.bodies = Collections.unmodifiableList(bodies);
        this.gm = gm;
        this.radii = radii;
        this.startTime = startTime;
        this.sampleInterval = sampleInterval;
        this.samples = samples;
        this.data = data;
    }

    /**
     * Forecasts the simulation's top body (the Sun) and its children from now.
     * @param duration seconds to forecast, at most MAX_DURATION
     */
    public static Ephemeris of(Simulation simulation, double duration) {
        if (simulation == null) {
            throw new IllegalArgumentException("Simulation cannot be null");
        }
        return of(simulation, simulation.getCentralBody(), duration);
    }

    /**
     * Forecasts a body, everything that orbits it, and its parents, from now.
     * Entry 0 is the center, then its children in order, then its parents.
     * @param duration seconds to forecast, at most MAX_DURATION
     */
    public static Ephemeris of(Simulation simulation, CelestialBody center, double duration) {
        if (simulation == null || center == null) {
            throw new IllegalArgumentException("Simulation and center cannot be null");
        }
        if (!(duration > 0) || duration > MAX_DURATION) {
            throw new IllegalArgumentException("Duration must be positive and at most 250 years");
        }
        List<CelestialBody> groups = new ArrayList<>();
        groups.add(center);
        groups.addAll(simulation.getChildren(center));
        int ancestorsFrom = groups.size();
        for (CelestialBody up = simulation.getParent(center); up != null; up = simulation.getParent(up)) {
            groups.add(up);
        }
        int n = groups.size();
        double[] x = new double[n];
        double[] y = new double[n];
        double[] z = new double[n];
        double[] vx = new double[n];
        double[] vy = new double[n];
        double[] vz = new double[n];
        double[] gm = new double[n];
        double[] radii = new double[n];
        for (int i = 0; i < n; i++) {
            CelestialBody main = groups.get(i);
            radii[i] = main.getRadius();
            // the center and its parents stand alone; each body orbiting the center is merged with its moons
            List<CelestialBody> members = i == 0 || i >= ancestorsFrom ? List.of(main) : family(simulation, main);
            double mass = 0;
            for (CelestialBody member : members) {
                mass += member.getMass();
                x[i] += member.getMass() * member.getPosition().getX();
                y[i] += member.getMass() * member.getPosition().getY();
                z[i] += member.getMass() * member.getPosition().getZ();
                vx[i] += member.getMass() * member.getVelocity().getX();
                vy[i] += member.getMass() * member.getVelocity().getY();
                vz[i] += member.getMass() * member.getVelocity().getZ();
            }
            x[i] /= mass;
            y[i] /= mass;
            z[i] /= mass;
            vx[i] /= mass;
            vy[i] /= mass;
            vz[i] /= mass;
            gm[i] = Constants.GRAVITATIONAL_CONSTANT * mass;
        }

        // sample often enough for the fastest orbit round the center
        double sampleInterval = MAX_SAMPLE_INTERVAL;
        for (int i = 1; i < ancestorsFrom; i++) {
            double dx = x[i] - x[0];
            double dy = y[i] - y[0];
            double dz = z[i] - z[0];
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double period = 2 * Math.PI * Math.sqrt(d * d * d / (gm[0] + gm[i]));
            sampleInterval = Math.min(sampleInterval, period / SAMPLES_PER_ORBIT);
        }
        int samples = (int) Math.ceil(duration / sampleInterval) + 2;
        if ((long) samples * n > MAX_SAMPLES * 10L) {
            throw new IllegalArgumentException("That forecast is too long for orbits this fast");
        }
        double[] data = new double[samples * n * STATE_SIZE];
        double h = sampleInterval / STEPS_PER_SAMPLE;
        double[] zero = new double[n];
        double[] ax = new double[n];
        double[] ay = new double[n];
        double[] az = new double[n];
        for (int sample = 0; sample < samples; sample++) {
            int base = sample * n * STATE_SIZE;
            for (int i = 0; i < n; i++) {
                int k = base + i * STATE_SIZE;
                data[k] = x[i];
                data[k + 1] = y[i];
                data[k + 2] = z[i];
                data[k + 3] = vx[i];
                data[k + 4] = vy[i];
                data[k + 5] = vz[i];
            }
            for (int step = 0; step < STEPS_PER_SAMPLE && sample < samples - 1; step++) {
                for (int stage = 0; stage < 4; stage++) {
                    double drift = DRIFT[stage] * h;
                    for (int i = 0; i < n; i++) {
                        x[i] += vx[i] * drift;
                        y[i] += vy[i] * drift;
                        z[i] += vz[i] * drift;
                    }
                    if (stage == 3) {
                        break;
                    }
                    Integrator.accelerations(x, y, z, gm, zero, zero, zero, ax, ay, az);
                    double kick = KICK[stage] * h;
                    for (int i = 0; i < n; i++) {
                        vx[i] += ax[i] * kick;
                        vy[i] += ay[i] * kick;
                        vz[i] += az[i] * kick;
                    }
                }
            }
        }
        return new Ephemeris(groups, gm, radii, simulation.getSimulationTime(), sampleInterval, samples, data);
    }

    /**
     * @return the body and everything that orbits it, all the way down
     */
    private static List<CelestialBody> family(Simulation simulation, CelestialBody body) {
        List<CelestialBody> all = new ArrayList<>();
        all.add(body);
        for (int i = 0; i < all.size(); i++) {
            all.addAll(simulation.getChildren(all.get(i)));
        }
        return all;
    }

    /**
     * @return seconds between saved samples
     */
    public double getSampleInterval() {
        return sampleInterval;
    }

    /**
     * @return the center, its children (each standing for itself and its moons), then its parents
     */
    public List<CelestialBody> getBodies() {
        return bodies;
    }

    /**
     * @return which entry stands for this body: the planet itself, or the planet a moon belongs to; -1 for neither
     */
    public int indexOf(CelestialBody body) {
        return bodies.indexOf(body);
    }

    public int size() {
        return bodies.size();
    }

    /**
     * @return G times the mass of the entry (a planet together with its moons)
     */
    public double getGm(int index) {
        return gm[index];
    }

    /**
     * @return the radius of the entry's main body
     */
    public double getRadius(int index) {
        return radii[index];
    }

    /**
     * @return simulation time the forecast starts at
     */
    public double getStartTime() {
        return startTime;
    }

    /**
     * @return simulation time the forecast ends at
     */
    public double getEndTime() {
        return startTime + (samples - 1) * sampleInterval;
    }

    /**
     * Fills in every entry's position and velocity at a simulation time.
     * @param out at least STATE_SIZE * size() long: x, y, z, vx, vy, vz for each entry in turn
     */
    public void stateAt(double time, double[] out) {
        double elapsed = time - startTime;
        if (elapsed < -1e-6 || time > getEndTime() + 1e-6) {
            throw new IllegalArgumentException("Time is outside the forecast");
        }
        int sample = (int) Math.floor(elapsed / sampleInterval);
        sample = Math.max(0, Math.min(samples - 2, sample));
        double dt = sampleInterval;
        double s = (elapsed - sample * dt) / dt;
        double s2 = s * s;
        double s3 = s2 * s;
        // cubic Hermite basis and its derivative (per second)
        double h00 = 2 * s3 - 3 * s2 + 1;
        double h10 = (s3 - 2 * s2 + s) * dt;
        double h01 = -2 * s3 + 3 * s2;
        double h11 = (s3 - s2) * dt;
        double d00 = (6 * s2 - 6 * s) / dt;
        double d10 = 3 * s2 - 4 * s + 1;
        double d01 = (-6 * s2 + 6 * s) / dt;
        double d11 = 3 * s2 - 2 * s;
        int n = bodies.size();
        int a = sample * n * STATE_SIZE;
        int b = a + n * STATE_SIZE;
        for (int i = 0; i < n; i++) {
            int k = i * STATE_SIZE;
            for (int axis = 0; axis < 3; axis++) {
                double p0 = data[a + k + axis];
                double v0 = data[a + k + 3 + axis];
                double p1 = data[b + k + axis];
                double v1 = data[b + k + 3 + axis];
                out[k + axis] = h00 * p0 + h10 * v0 + h01 * p1 + h11 * v1;
                out[k + 3 + axis] = d00 * p0 + d10 * v0 + d01 * p1 + d11 * v1;
            }
        }
    }

    /**
     * @return one entry's position at a simulation time
     */
    public Vector3D positionAt(int index, double time) {
        double[] out = new double[bodies.size() * STATE_SIZE];
        stateAt(time, out);
        int k = index * STATE_SIZE;
        return new Vector3D(out[k], out[k + 1], out[k + 2]);
    }

    /**
     * @return one entry's velocity at a simulation time
     */
    public Vector3D velocityAt(int index, double time) {
        double[] out = new double[bodies.size() * STATE_SIZE];
        stateAt(time, out);
        int k = index * STATE_SIZE + 3;
        return new Vector3D(out[k], out[k + 1], out[k + 2]);
    }
}
