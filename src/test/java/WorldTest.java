import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * WorldTest
 * JUnit 5 tests for World and the bundled solar_system.json: the file loads,
 * its numbers match known astronomy, and the bodies move the way the real
 * ones do once the simulation runs.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */
public class WorldTest {

    private static final double AU = 1.495978707e11;
    private static final double DAY = 86400.0;

    private static Simulation solarSystem() {
        List<CelestialBody> world = World.loadDefault();
        CelestialBody earth = world.stream().filter(b -> b.getName().equals("Earth")).findFirst().orElseThrow();
        // a ship parked far from everything, since a simulation needs one
        Spacecraft ship = new Spacecraft("Probe", 1, earth.getPosition().add(new Vector3D(0, 5e10)), earth.getVelocity());
        return new Simulation(world, ship, 60.0);
    }

    private static double distance(Simulation simulation, String a, String b) {
        return simulation.getBody(a).getPosition().distanceTo(simulation.getBody(b).getPosition());
    }

    @Test
    public void containsSunPlanetsAndMoonsTest() {
        List<String> names = World.loadDefault().stream().map(Body::getName).toList();
        assertEquals(List.of("Sun", "Mercury", "Venus", "Earth", "Mars", "Jupiter", "Saturn", "Uranus", "Neptune",
                "Moon", "Phobos", "Deimos", "Io", "Europa", "Ganymede", "Callisto", "Enceladus", "Rhea", "Titan",
                "Triton"), names);
    }

    @Test
    public void hierarchyTest() {
        Simulation simulation = solarSystem();
        CelestialBody sun = simulation.getBody("Sun");
        assertSame(sun, simulation.getCentralBody());
        assertEquals(8, simulation.getChildren(sun).size());
        assertSame(simulation.getBody("Earth"), simulation.getParent(simulation.getBody("Moon")));
        assertEquals(4, simulation.getChildren(simulation.getBody("Jupiter")).size());
        assertEquals(List.of("Enceladus", "Rhea", "Titan"),
                simulation.getChildren(simulation.getBody("Saturn")).stream().map(Body::getName).toList());
    }

    @Test
    public void massesAndRadiiMatchKnownValuesTest() {
        Simulation simulation = solarSystem();
        // reference values from the NASA planetary fact sheets
        assertEquals(1.989e30, simulation.getBody("Sun").getMass(), 0.001e30);
        assertEquals(5.972e24, simulation.getBody("Earth").getMass(), 0.001e24);
        assertEquals(7.346e22, simulation.getBody("Moon").getMass(), 0.002e22);
        assertEquals(1.898e27, simulation.getBody("Jupiter").getMass(), 0.001e27);
        assertEquals(6.4169e23, simulation.getBody("Mars").getMass(), 0.0005e23);
        assertEquals(Constants.EARTH_RADIUS, simulation.getBody("Earth").getRadius());
        assertEquals(Constants.MOON_RADIUS, simulation.getBody("Moon").getRadius());
        assertEquals(69_911_000, simulation.getBody("Jupiter").getRadius());
        assertEquals("#2E7FD9", simulation.getBody("Earth").getColor());
    }

    @Test
    public void earthIsNearPerihelionAtJ2000Test() {
        // on 2000-01-01 Earth was 0.9833 AU from the Sun (perihelion is in early January)
        Simulation simulation = solarSystem();
        assertEquals(0.9833, distance(simulation, "Earth", "Sun") / AU, 0.0005);
        double speed = simulation.getBody("Earth").getVelocity().subtract(simulation.getBody("Sun").getVelocity()).magnitude();
        assertEquals(30_270, speed, 100);
    }

    @Test
    public void bodiesStartWithinTheirOrbitsTest() {
        Simulation simulation = solarSystem();
        // perihelion and aphelion distances in AU (a(1 - e), a(1 + e))
        Object[][] planets = {
            {"Mercury", 0.3075, 0.4667}, {"Venus", 0.7184, 0.7282}, {"Mars", 1.3814, 1.6660},
            {"Jupiter", 4.950, 5.455}, {"Saturn", 9.023, 10.050}, {"Uranus", 18.28, 20.10}, {"Neptune", 29.81, 30.33}
        };
        for (Object[] planet : planets) {
            double r = distance(simulation, (String) planet[0], "Sun") / AU;
            assertTrue(r >= (double) planet[1] && r <= (double) planet[2], planet[0] + " at " + r + " AU");
        }
        // the Moon is always between perigee (356,400 km) and apogee (406,700 km)
        double moon = distance(simulation, "Moon", "Earth");
        assertTrue(moon > 356_000_000 && moon < 407_000_000, "Moon at " + moon);
        assertEquals(1_070_400_000, distance(simulation, "Ganymede", "Jupiter"), 0.002 * 1_070_400_000);
        assertEquals(1_221_900_000, distance(simulation, "Titan", "Saturn"), 0.03 * 1_221_900_000);
    }

    @Test
    public void zeroTotalMomentumTest() {
        Simulation simulation = solarSystem();
        Vector3D momentum = new Vector3D(0, 0);
        double largest = 0;
        for (Body body : simulation.getCelestialBodies()) {
            Vector3D p = body.getVelocity().scale(body.getMass());
            momentum = momentum.add(p);
            largest = Math.max(largest, p.magnitude());
        }
        // zero up to rounding: Jupiter alone carries about 2.5e31 kg m/s
        assertEquals(0.0, momentum.magnitude(), 1e-12 * largest);
        // the Sun wobbles around the barycenter at about 12 m/s, mostly because of Jupiter
        double sunSpeed = simulation.getBody("Sun").getVelocity().magnitude();
        assertTrue(sunSpeed > 8 && sunSpeed < 20, "Sun speed " + sunSpeed);
    }

    @Test
    public void tritonOrbitsBackwardsTest() {
        Simulation simulation = solarSystem();
        assertTrue(spin(simulation, "Triton", "Neptune") < 0, "Triton is retrograde");
        assertTrue(spin(simulation, "Titan", "Saturn") > 0);
        assertTrue(spin(simulation, "Earth", "Sun") > 0);
    }

    private double spin(Simulation simulation, String body, String parent) {
        Vector3D r = simulation.getBody(body).getPosition().subtract(simulation.getBody(parent).getPosition());
        Vector3D v = simulation.getBody(body).getVelocity().subtract(simulation.getBody(parent).getVelocity());
        return r.crossZ(v);
    }

    @Test
    public void earthReturnsAfterOneYearTest() {
        // one sidereal year (365.256 days) later Earth is back where it started
        Simulation simulation = solarSystem();
        simulation.setTimeStep(3600);
        Vector3D start = simulation.getBody("Earth").getPosition().subtract(simulation.getBody("Sun").getPosition());
        simulation.start();
        int steps = (int) Math.round(365.256 * 24);
        for (int i = 0; i < steps; i++) {
            simulation.update();
        }
        Vector3D end = simulation.getBody("Earth").getPosition().subtract(simulation.getBody("Sun").getPosition());
        // the Moon swings Earth up to 4,700 km around their barycenter, and the planets tug a little
        assertEquals(0.0, end.distanceTo(start) / AU, 0.0005);
    }

    @Test
    public void moonStaysBetweenPerigeeAndApogeeTest() {
        Simulation simulation = solarSystem();
        simulation.start();
        double closest = Double.POSITIVE_INFINITY;
        double farthest = 0;
        // two months in 1-minute steps, with the Sun stretching the Moon's orbit as it really does
        for (int i = 0; i < (int) (60 * DAY / 60); i++) {
            simulation.update();
            double d = distance(simulation, "Moon", "Earth");
            closest = Math.min(closest, d);
            farthest = Math.max(farthest, d);
        }
        assertTrue(closest > 350_000_000 && closest < 370_000_000, "perigee " + closest);
        assertTrue(farthest > 400_000_000 && farthest < 410_000_000, "apogee " + farthest);
    }

    @Test
    public void ioOrbitPeriodTest() {
        // Io goes round Jupiter in 1.769 days
        Simulation simulation = solarSystem();
        Vector3D start = simulation.getBody("Io").getPosition().subtract(simulation.getBody("Jupiter").getPosition());
        simulation.start();
        double angle = 0;
        Vector3D previous = start;
        int steps = 0;
        while (angle < 2 * Math.PI) {
            simulation.update();
            steps++;
            Vector3D now = simulation.getBody("Io").getPosition().subtract(simulation.getBody("Jupiter").getPosition());
            angle += Math.atan2(previous.crossZ(now), previous.dot(now));
            previous = now;
        }
        assertEquals(1.769, steps * 60.0 / DAY, 0.005);
    }

    @Test
    public void solveKeplerTest() {
        for (double e : new double[] {0.0, 0.2, 0.6, 0.95}) {
            for (double m = -3; m <= 3; m += 0.5) {
                double big = World.solveKepler(m, e);
                assertEquals(Math.IEEEremainder(m, 2 * Math.PI), big - e * Math.sin(big), 1e-12);
            }
        }
    }

    @Test
    public void loadsCustomWorldTest() {
        String json = """
            {"bodies": [
              {"name": "Star", "massKg": 2e30, "radiusMeters": 7e8},
              {"name": "Rock", "parent": "Star", "massKg": 6e24, "radiusMeters": 6.4e6, "color": "#112233",
               "orbit": {"semiMajorAxisMeters": 1.5e11, "eccentricity": 0, "longitudeOfPeriapsisDegrees": 0,
                         "meanLongitudeDegrees": 90}}
            ]}""";
        List<CelestialBody> world = World.load(new StringReader(json));
        assertEquals(2, world.size());
        CelestialBody star = world.get(0);
        CelestialBody rock = world.get(1);
        assertSame(star, rock.getParent());
        assertEquals("#112233", rock.getColor());
        // circular orbit at 90 degrees: straight above the star, moving in -x
        Vector3D r = rock.getPosition().subtract(star.getPosition());
        assertEquals(1.5e11, r.magnitude(), 1.0);
        assertEquals(0.0, r.getX(), 1.0);
        double speed = Math.sqrt(Constants.GRAVITATIONAL_CONSTANT * 2.000006e30 / 1.5e11);
        assertEquals(-speed, rock.getVelocity().subtract(star.getVelocity()).getX(), 1e-6);
    }

    @Test
    public void rejectsBadWorldFilesTest() {
        String[] bad = {
            "not json",
            "{}",
            "{\"bodies\": []}",
            "{\"bodies\": [{\"name\": \"Star\", \"radiusMeters\": 1}]}",
            "{\"bodies\": [{\"name\": \"Star\", \"massKg\": 1, \"radiusMeters\": 1, \"parent\": \"X\"}]}",
            "{\"bodies\": [{\"name\": \"Star\", \"massKg\": 1, \"radiusMeters\": 1},"
                + "{\"name\": \"Rock\", \"parent\": \"Nowhere\", \"massKg\": 1, \"radiusMeters\": 1,"
                + "\"orbit\": {\"semiMajorAxisMeters\": 1e9, \"eccentricity\": 0}}]}",
            "{\"bodies\": [{\"name\": \"Star\", \"massKg\": 1, \"radiusMeters\": 1},"
                + "{\"name\": \"Rock\", \"parent\": \"Star\", \"massKg\": 1, \"radiusMeters\": 1,"
                + "\"orbit\": {\"semiMajorAxisMeters\": 1e9, \"eccentricity\": 1.5}}]}",
            "{\"bodies\": [{\"name\": \"Star\", \"massKg\": 1, \"radiusMeters\": 1},"
                + "{\"name\": \"Star\", \"parent\": \"Star\", \"massKg\": 1, \"radiusMeters\": 1,"
                + "\"orbit\": {\"semiMajorAxisMeters\": 1e9, \"eccentricity\": 0}}]}"
        };
        for (String json : bad) {
            assertThrows(IllegalArgumentException.class, () -> World.load(new StringReader(json)), json);
        }
    }

    // ---------- 3D ----------

    /** The orbit's plane relative to its parent: {inclination, ascending node} in degrees. */
    private static double[] plane(Simulation simulation, String body, String parent) {
        Vector3D r = simulation.getBody(body).getPosition().subtract(simulation.getBody(parent).getPosition());
        Vector3D v = simulation.getBody(body).getVelocity().subtract(simulation.getBody(parent).getVelocity());
        Vector3D h = r.cross(v);
        double inclination = Math.toDegrees(h.angle(Vector3D.UNIT_Z));
        double node = Math.toDegrees(Math.atan2(h.getX(), -h.getY()));
        return new double[] {inclination, node < 0 ? node + 360 : node};
    }

    private static void assertPlane(Simulation simulation, String body, String parent, double inclination,
            double node) {
        double[] actual = plane(simulation, body, parent);
        assertEquals(inclination, actual[0], 0.1, body + " inclination");
        assertEquals(node, actual[1], 0.5, body + " ascending node");
    }

    @Test
    public void orbitsAreTiltedTest() {
        Simulation simulation = solarSystem();
        // planets: JPL J2000 elements
        assertPlane(simulation, "Mercury", "Sun", 7.005, 48.33);
        assertPlane(simulation, "Venus", "Sun", 3.395, 76.68);
        assertPlane(simulation, "Saturn", "Sun", 2.486, 113.66);
        assertEquals(0.0, plane(simulation, "Earth", "Sun")[0], 0.1, "Earth defines the ecliptic");
        // the Moon is tilted about 5 degrees
        assertPlane(simulation, "Moon", "Earth", 5.145, 125.08);
        // Saturn's moons orbit in its equator, tilted like its rings
        assertPlane(simulation, "Titan", "Saturn", 28.05, 169.53);
        assertPlane(simulation, "Enceladus", "Saturn", 28.05, 169.53);
        assertPlane(simulation, "Io", "Jupiter", 2.22, 337.82);
        assertPlane(simulation, "Phobos", "Mars", 26.72, 82.91);
        // Triton goes round backwards (more than 90 degrees)
        assertPlane(simulation, "Triton", "Neptune", 130.26, 215.84);
    }

    @Test
    public void moonRisesAboveTheEclipticTest() {
        // over a month the Moon climbs and sinks about 384,400 km x sin 5.1 degrees, some 34,000 km
        Simulation simulation = solarSystem();
        simulation.setTimeStep(600);
        simulation.start();
        double highest = Double.NEGATIVE_INFINITY;
        double lowest = Double.POSITIVE_INFINITY;
        while (simulation.getSimulationTime() < 28 * DAY) {
            simulation.update();
            double z = simulation.getBody("Moon").getPosition().getZ() - simulation.getBody("Earth").getPosition().getZ();
            highest = Math.max(highest, z);
            lowest = Math.min(lowest, z);
        }
        assertEquals(34_000e3, highest, 3_000e3);
        assertEquals(-34_000e3, lowest, 3_000e3);
        // and its orbit is still tilted the same way afterwards
        assertEquals(5.145, plane(simulation, "Moon", "Earth")[0], 0.3);
    }

    @Test
    public void untiltedOrbitStaysFlatTest() {
        String json = """
            {"bodies": [
              {"name": "Star", "massKg": 2e30, "radiusMeters": 7e8},
              {"name": "Rock", "parent": "Star", "massKg": 6e24, "radiusMeters": 6.4e6,
               "orbit": {"semiMajorAxisMeters": 1.5e11, "eccentricity": 0.1, "longitudeOfPeriapsisDegrees": 30,
                         "longitudeOfAscendingNodeDegrees": 70, "meanLongitudeDegrees": 90}}
            ]}""";
        for (CelestialBody body : World.load(new StringReader(json))) {
            assertEquals(0.0, body.getPosition().getZ(), 0.0, body.getName());
            assertEquals(0.0, body.getVelocity().getZ(), 0.0, body.getName());
        }
    }

    @Test
    public void tiltedOrbitTest() {
        // tilted 90 degrees about the node at longitude 0: the orbit stands up in the xz plane
        String json = """
            {"bodies": [
              {"name": "Star", "massKg": 2e30, "radiusMeters": 7e8},
              {"name": "Rock", "parent": "Star", "massKg": 1, "radiusMeters": 1,
               "orbit": {"semiMajorAxisMeters": 1.5e11, "eccentricity": 0, "inclinationDegrees": 90,
                         "longitudeOfAscendingNodeDegrees": 0, "longitudeOfPeriapsisDegrees": 0,
                         "meanLongitudeDegrees": 90}}
            ]}""";
        List<CelestialBody> world = World.load(new StringReader(json));
        Vector3D r = world.get(1).getPosition().subtract(world.get(0).getPosition());
        // 90 degrees past the node, at the very top of the orbit
        assertEquals(0.0, r.getX(), 1.0);
        assertEquals(0.0, r.getY(), 1.0);
        assertEquals(1.5e11, r.getZ(), 1.0);
    }

    @Test
    public void rejectsBadTiltsTest() {
        String[] bad = {
            "{\"bodies\": [{\"name\": \"Star\", \"massKg\": 1, \"radiusMeters\": 1},"
                + "{\"name\": \"Rock\", \"parent\": \"Star\", \"massKg\": 1, \"radiusMeters\": 1,"
                + "\"orbit\": {\"semiMajorAxisMeters\": 1e9, \"eccentricity\": 0, \"inclinationDegrees\": 200}}]}",
            "{\"bodies\": [{\"name\": \"Star\", \"massKg\": 1, \"radiusMeters\": 1},"
                + "{\"name\": \"Rock\", \"parent\": \"Star\", \"massKg\": 1, \"radiusMeters\": 1,"
                + "\"orbit\": {\"semiMajorAxisMeters\": 1e9, \"eccentricity\": 0, \"inclinationDegrees\": 10,"
                + "\"retrograde\": true}}]}"
        };
        for (String json : bad) {
            assertThrows(IllegalArgumentException.class, () -> World.load(new StringReader(json)), json);
        }
    }
}
