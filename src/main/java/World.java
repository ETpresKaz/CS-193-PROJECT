import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * World class
 * Builds the planets and moons from a JSON data file (by default the bundled
 * solar_system.json). Each body gives its mass, radius and color, and every
 * body except the first gives its parent and its orbit around that parent:
 *
 *   semi-major axis a, eccentricity e, inclination i, longitude of the
 *   ascending node Om, longitude of periapsis w, mean longitude L
 *
 * all in the J2000 ecliptic frame (xy is the plane of Earth's orbit). The
 * orbit is turned into a position and velocity with Kepler's equation:
 *
 *   mean anomaly       M = L - w
 *   eccentric anomaly  M = E - e sin E             (solved with Newton's method)
 *   true anomaly       nu = 2 atan2(sqrt(1 + e) sin(E / 2), sqrt(1 - e) cos(E / 2))
 *   distance           r = a (1 - e cos E)
 *   speed components   sqrt(mu / p) (-sin nu, e + cos nu),  p = a (1 - e^2),  mu = G (M + m)
 *
 * which lie in the orbit's own plane, with periapsis along x. They are then
 * turned into the ecliptic frame by three rotations:
 *
 *   R_z(Om) R_x(i) R_z(om),   argument of periapsis om = w - Om
 *
 * turn periapsis round from the node, tilt the plane up about the node line,
 * then swing the node line round to its longitude. With i = 0 this is a
 * single turn by w in the xy plane. An orbit describes the barycenter of the body and its
 * own moons (the Earth-Moon barycenter for Earth), so each body is offset
 * from that point by its moons' pull. The first body is placed so the whole
 * system's barycenter is at the origin with zero total momentum.
 * @author Ethan Kazenske
 * @version 2.0
 * @since 2026-12-15
 */

public final class World {
    public static final String DEFAULT_RESOURCE = "/solar_system.json";
    private static final Gson GSON = new Gson();

    private World() {
        // Prevent instantiation
    }

    // ---------- the shape of the JSON file (Gson fills these in) ----------

    private static final class WorldData {
        private List<BodyData> bodies;
    }

    private static final class BodyData {
        private String name;
        private String parent;
        private Double massKg;
        private Double radiusMeters;
        private String color;
        private OrbitData orbit;
    }

    private static final class OrbitData {
        private Double semiMajorAxisMeters;
        private Double eccentricity;
        private double inclinationDegrees;
        private double longitudeOfAscendingNodeDegrees;
        private double longitudeOfPeriapsisDegrees;
        private double meanLongitudeDegrees;
        private boolean retrograde;
    }

    /**
     * Position and velocity of a body's system relative to its parent.
     */
    private record State(Vector3D position, Vector3D velocity) { }

    // ---------- loading ----------

    /**
     * @return the bundled solar system: the Sun, the 8 planets and their major moons
     */
    public static List<CelestialBody> loadDefault() {
        try (InputStream in = World.class.getResourceAsStream(DEFAULT_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + DEFAULT_RESOURCE);
            }
            return load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + DEFAULT_RESOURCE, e);
        }
    }

    public static List<CelestialBody> load(Path file) throws IOException {
        if (file == null) {
            throw new IllegalArgumentException("File cannot be null");
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return load(reader);
        }
    }

    /**
     * @return the bodies in file order, ready to pass to Simulation
     */
    public static List<CelestialBody> load(Reader reader) {
        if (reader == null) {
            throw new IllegalArgumentException("Reader cannot be null");
        }
        WorldData data;
        try {
            data = GSON.fromJson(reader, WorldData.class);
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("World file is not valid JSON: " + e.getMessage(), e);
        }
        if (data == null || data.bodies == null || data.bodies.isEmpty()) {
            throw new IllegalArgumentException("World file has no bodies");
        }
        return build(data.bodies);
    }

    private static List<CelestialBody> build(List<BodyData> bodies) {
        Map<String, BodyData> byName = new HashMap<>();
        Map<String, List<BodyData>> children = new HashMap<>();
        for (int i = 0; i < bodies.size(); i++) {
            BodyData body = bodies.get(i);
            validate(body, i == 0, byName);
            byName.put(body.name, body);
            children.put(body.name, new ArrayList<>());
            if (i > 0) {
                children.get(body.parent).add(body);
            }
        }

        // mass of each body plus everything that orbits it (children come later in the list)
        Map<String, Double> systemMass = new HashMap<>();
        for (int i = bodies.size() - 1; i >= 0; i--) {
            BodyData body = bodies.get(i);
            double total = body.massKg;
            for (BodyData child : children.get(body.name)) {
                total += systemMass.get(child.name);
            }
            systemMass.put(body.name, total);
        }

        Map<String, State> relative = new HashMap<>();
        for (int i = 1; i < bodies.size(); i++) {
            BodyData body = bodies.get(i);
            double mu = Constants.GRAVITATIONAL_CONSTANT * (byName.get(body.parent).massKg + systemMass.get(body.name));
            relative.put(body.name, orbitState(body.orbit, mu));
        }

        // walk down the tree: place each body, then its children around it
        Map<String, State> absolute = new HashMap<>();
        absolute.put(bodies.get(0).name, new State(Vector3D.ZERO, Vector3D.ZERO));
        Map<String, CelestialBody> built = new HashMap<>();
        List<CelestialBody> result = new ArrayList<>();
        for (BodyData body : bodies) {
            // absolute holds this body's system barycenter; shift to the body itself
            State barycenter = absolute.get(body.name);
            Vector3D position = barycenter.position();
            Vector3D velocity = barycenter.velocity();
            double total = systemMass.get(body.name);
            for (BodyData child : children.get(body.name)) {
                double weight = systemMass.get(child.name) / total;
                State offset = relative.get(child.name);
                position = position.subtract(offset.position().scale(weight));
                velocity = velocity.subtract(offset.velocity().scale(weight));
            }
            for (BodyData child : children.get(body.name)) {
                State offset = relative.get(child.name);
                absolute.put(child.name, new State(position.add(offset.position()), velocity.add(offset.velocity())));
            }
            CelestialBody parent = body.parent == null ? null : built.get(body.parent);
            CelestialBody made = new CelestialBody(body.name, body.massKg, position, velocity, body.radiusMeters,
                    parent, body.color);
            built.put(body.name, made);
            result.add(made);
        }
        return result;
    }

    private static void validate(BodyData body, boolean first, Map<String, BodyData> earlier) {
        if (body == null || body.name == null || body.name.isEmpty()) {
            throw new IllegalArgumentException("Every body needs a name");
        }
        String name = body.name;
        if (earlier.containsKey(name)) {
            throw new IllegalArgumentException("Two bodies are named " + name);
        }
        if (body.massKg == null || body.massKg <= 0) {
            throw new IllegalArgumentException(name + " needs a positive massKg");
        }
        if (body.radiusMeters == null || body.radiusMeters <= 0) {
            throw new IllegalArgumentException(name + " needs a positive radiusMeters");
        }
        if (first) {
            if (body.parent != null || body.orbit != null) {
                throw new IllegalArgumentException("The first body, " + name + ", cannot have a parent or orbit");
            }
            return;
        }
        if (body.parent == null || !earlier.containsKey(body.parent)) {
            throw new IllegalArgumentException(name + " needs a parent listed before it");
        }
        OrbitData orbit = body.orbit;
        if (orbit == null) {
            throw new IllegalArgumentException(name + " needs an orbit");
        }
        if (orbit.semiMajorAxisMeters == null || orbit.semiMajorAxisMeters <= 0) {
            throw new IllegalArgumentException(name + " needs a positive semiMajorAxisMeters");
        }
        if (orbit.eccentricity == null || orbit.eccentricity < 0 || orbit.eccentricity >= 1) {
            throw new IllegalArgumentException(name + " needs an eccentricity from 0 up to (not including) 1");
        }
        if (orbit.inclinationDegrees < 0 || orbit.inclinationDegrees > 180) {
            throw new IllegalArgumentException(name + " needs an inclinationDegrees from 0 to 180");
        }
        if (orbit.retrograde && orbit.inclinationDegrees != 0) {
            throw new IllegalArgumentException(name + " is tilted and retrograde: give an inclination over 90 degrees instead");
        }
    }

    /**
     * Position and velocity on an elliptical orbit, relative to the parent.
     */
    private static State orbitState(OrbitData orbit, double mu) {
        double a = orbit.semiMajorAxisMeters;
        double e = orbit.eccentricity;
        double periapsis = Math.toRadians(orbit.longitudeOfPeriapsisDegrees);
        double node = Math.toRadians(orbit.longitudeOfAscendingNodeDegrees);
        double inclination = Math.toRadians(orbit.inclinationDegrees);
        double argumentOfPeriapsis = periapsis - node;
        double meanAnomaly = Math.toRadians(orbit.meanLongitudeDegrees) - periapsis;
        double eccentricAnomaly = solveKepler(meanAnomaly, e);
        double trueAnomaly = 2 * Math.atan2(Math.sqrt(1 + e) * Math.sin(eccentricAnomaly / 2),
                Math.sqrt(1 - e) * Math.cos(eccentricAnomaly / 2));
        double r = a * (1 - e * Math.cos(eccentricAnomaly));
        double p = a * (1 - e * e);
        double speedScale = Math.sqrt(mu / p);
        // in the orbit's own plane, periapsis along x
        Vector3D position = new Vector3D(r * Math.cos(trueAnomaly), r * Math.sin(trueAnomaly));
        Vector3D velocity = new Vector3D(-speedScale * Math.sin(trueAnomaly), speedScale * (e + Math.cos(trueAnomaly)));
        position = toEcliptic(position, argumentOfPeriapsis, inclination, node);
        velocity = toEcliptic(velocity, argumentOfPeriapsis, inclination, node);
        if (orbit.retrograde) {
            // mirror across the x axis: same shape, angles run clockwise
            position = new Vector3D(position.getX(), -position.getY());
            velocity = new Vector3D(velocity.getX(), -velocity.getY());
        }
        return new State(position, velocity);
    }

    /**
     * R_z(node) R_x(inclination) R_z(argumentOfPeriapsis): from the orbit's own plane to the ecliptic.
     */
    static Vector3D toEcliptic(Vector3D v, double argumentOfPeriapsis, double inclination, double node) {
        return v.rotateAboutZ(argumentOfPeriapsis).rotateAbout(Vector3D.UNIT_X, inclination).rotateAboutZ(node);
    }

    /**
     * Solves Kepler's equation M = E - e sin E for E with Newton's method.
     */
    static double solveKepler(double meanAnomaly, double e) {
        double m = Math.IEEEremainder(meanAnomaly, 2 * Math.PI);
        double eccentricAnomaly = e < 0.8 ? m : Math.PI;
        for (int i = 0; i < 50; i++) {
            double f = eccentricAnomaly - e * Math.sin(eccentricAnomaly) - m;
            double step = f / (1 - e * Math.cos(eccentricAnomaly));
            eccentricAnomaly -= step;
            if (Math.abs(step) < 1e-15) {
                break;
            }
        }
        return eccentricAnomaly;
    }
}
