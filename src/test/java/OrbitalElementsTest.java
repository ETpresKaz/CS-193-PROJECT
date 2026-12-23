import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * OrbitalElementsTest
 * JUnit 5 tests for OrbitalElements
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */
public class OrbitalElementsTest {

    private static final double MU = Constants.GRAVITATIONAL_CONSTANT * Constants.EARTH_MASS;
    private static final double LEO = Constants.EARTH_RADIUS + 400_000;

    private CelestialBody earth() {
        return new CelestialBody("Earth", Constants.EARTH_MASS, new Vector3D(0, 0), new Vector3D(0, 0), Constants.EARTH_RADIUS);
    }

    private Body ship(double r, double speed) {
        return new Body("Ship", 1000, new Vector3D(r, 0), new Vector3D(0, speed));
    }

    @Test
    public void circularOrbitTest() {
        OrbitalElements orbit = OrbitalElements.of(ship(LEO, Math.sqrt(MU / LEO)), earth());
        assertTrue(orbit.isBound());
        assertEquals(0.0, orbit.getEccentricity(), 1e-12);
        assertEquals(LEO, orbit.getSemiMajorAxis(), 1e-3);
        assertEquals(LEO, orbit.getPeriapsis(), 1e-3);
        assertEquals(LEO, orbit.getApoapsis(), 1e-3);
        assertEquals(LEO, orbit.getRadius(), 1e-9);
        // a 400 km orbit takes about 92.4 minutes
        assertEquals(2 * Math.PI * Math.sqrt(Math.pow(LEO, 3) / MU), orbit.getPeriod(), 1e-6);
        assertEquals(92.4, orbit.getPeriod() / 60, 0.1);
    }

    @Test
    public void ellipticalOrbitTest() {
        // same as the elliptical scenario: 15% faster than circular at 400 km, so this is periapsis
        double speed = 1.15 * Math.sqrt(MU / LEO);
        OrbitalElements orbit = OrbitalElements.of(ship(LEO, speed), earth());
        double a = 1.0 / (2.0 / LEO - speed * speed / MU);
        double apoapsis = 2 * a - LEO;
        assertEquals(a, orbit.getSemiMajorAxis(), 1e-3);
        assertEquals(LEO, orbit.getPeriapsis(), 1e-3);
        assertEquals(apoapsis, orbit.getApoapsis(), 1e-3);
        assertEquals((apoapsis - LEO) / (apoapsis + LEO), orbit.getEccentricity(), 1e-12);
    }

    @Test
    public void escapeTrajectoryTest() {
        double escapeSpeed = Math.sqrt(2 * MU / LEO);
        OrbitalElements orbit = OrbitalElements.of(ship(LEO, escapeSpeed * 1.1), earth());
        assertFalse(orbit.isBound());
        assertTrue(orbit.getEccentricity() > 1);
        assertTrue(orbit.getSemiMajorAxis() < 0);
        assertEquals(LEO, orbit.getPeriapsis(), 1e-3);
        assertEquals(Double.POSITIVE_INFINITY, orbit.getApoapsis());
        assertEquals(Double.POSITIVE_INFINITY, orbit.getPeriod());
    }

    @Test
    public void relativeToMovingBodyTest() {
        // a moon moving at 1 km/s with a ship in circular orbit around it gives the same orbit
        double moonMu = Constants.GRAVITATIONAL_CONSTANT * Constants.MOON_MASS;
        double r = Constants.MOON_RADIUS + 100_000;
        Vector3D moonVelocity = new Vector3D(-1000, 300);
        CelestialBody moon = new CelestialBody("Moon", Constants.MOON_MASS, new Vector3D(5e8, 2e8), moonVelocity, Constants.MOON_RADIUS);
        Body ship = new Body("Ship", 1000, moon.getPosition().add(new Vector3D(0, r)),
                moonVelocity.add(new Vector3D(-Math.sqrt(moonMu / r), 0)));
        OrbitalElements orbit = OrbitalElements.of(ship, moon);
        assertEquals(moonMu, orbit.getMu(), 1e-3);
        assertEquals(0.0, orbit.getEccentricity(), 1e-9);
        assertEquals(r, orbit.getApoapsis(), 1e-3);
    }

    @Test
    public void apsesMatchSimulationTest() {
        // fly the elliptical scenario for one orbit and check the real closest and farthest points
        Simulation simulation = Scenarios.ellipticalOrbit(1.0);
        CelestialBody earth = simulation.getBody("Earth");
        OrbitalElements predicted = OrbitalElements.of(simulation.getShip(), earth);
        double min = Double.POSITIVE_INFINITY;
        double max = 0;
        simulation.start();
        for (int i = 0; i < (int) predicted.getPeriod(); i++) {
            simulation.update();
            double r = simulation.getShip().getPosition().distanceTo(earth.getPosition());
            min = Math.min(min, r);
            max = Math.max(max, r);
        }
        assertEquals(predicted.getPeriapsis(), min, 1_000);
        assertEquals(predicted.getApoapsis(), max, 1_000);
    }

    @Test
    public void elementsStayConstantWhileCoastingTest() {
        Simulation simulation = Scenarios.ellipticalOrbit(1.0);
        OrbitalElements before = OrbitalElements.of(simulation.getShip(), simulation.getBody("Earth"));
        simulation.start();
        for (int i = 0; i < 3000; i++) {
            simulation.update();
        }
        OrbitalElements after = OrbitalElements.of(simulation.getShip(), simulation.getBody("Earth"));
        assertEquals(before.getSemiMajorAxis(), after.getSemiMajorAxis(), 10);
        assertEquals(before.getEccentricity(), after.getEccentricity(), 1e-5);
    }

    @Test
    public void timeToPeriapsisOnEllipseTest() {
        // the elliptical scenario starts at periapsis, so the next one is a full lap away
        Simulation simulation = Scenarios.ellipticalOrbit(1.0);
        OrbitalElements start = OrbitalElements.of(simulation.getShip(), simulation.getBody("Earth"));
        assertEquals(start.getPeriod(), start.getTimeToPeriapsis(), 1.0);
        simulation.start();
        for (int i = 0; i < 3000; i++) {
            simulation.update();
        }
        OrbitalElements later = OrbitalElements.of(simulation.getShip(), simulation.getBody("Earth"));
        assertEquals(start.getPeriod() - 3000, later.getTimeToPeriapsis(), 2.0);
        // past apoapsis, heading back in: still counts down correctly
        for (int i = 0; i < (int) (start.getPeriod() / 2); i++) {
            simulation.update();
        }
        OrbitalElements returning = OrbitalElements.of(simulation.getShip(), simulation.getBody("Earth"));
        assertEquals(start.getPeriod() - 3000 - (int) (start.getPeriod() / 2), returning.getTimeToPeriapsis(), 2.0);
    }

    @Test
    public void timeToPeriapsisOnHyperbolaTest() {
        // a fast ship coming in from far away: compare with the predictor's closest approach time
        CelestialBody earth = earth();
        Spacecraft ship = new Spacecraft("Ship", 1000, new Vector3D(5e7, 2e7), new Vector3D(-9000, 0));
        OrbitalElements orbit = OrbitalElements.of(ship, earth);
        assertFalse(orbit.isBound());
        TrajectoryPredictor.Prediction prediction = TrajectoryPredictor.predict(new Simulation(earth, ship, 1.0), 20_000);
        assertEquals(prediction.getClosestApproachTime(earth), orbit.getTimeToPeriapsis(), 20.0);
        // going away it never comes back
        Body leaving = new Body("Ship", 1000, new Vector3D(5e7, 2e7), new Vector3D(9000, 0));
        assertEquals(Double.POSITIVE_INFINITY, OrbitalElements.of(leaving, earth).getTimeToPeriapsis());
    }

    @Test
    public void timeToPeriapsisOnCircleIsZeroTest() {
        OrbitalElements orbit = OrbitalElements.of(ship(LEO, Math.sqrt(MU / LEO)), earth());
        assertEquals(0.0, orbit.getTimeToPeriapsis());
    }

    @Test
    public void invalidArgumentsTest() {
        CelestialBody earth = earth();
        assertThrows(IllegalArgumentException.class, () -> OrbitalElements.of(null, earth));
        assertThrows(IllegalArgumentException.class, () -> OrbitalElements.of(ship(LEO, 7000), null));
        Body atCenter = new Body("Ship", 1000, new Vector3D(0, 0), new Vector3D(0, 0));
        assertThrows(IllegalArgumentException.class, () -> OrbitalElements.of(atCenter, earth));
    }

    // ---------- 3D ----------

    @Test
    public void flatOrbitHasNoTiltTest() {
        OrbitalElements orbit = OrbitalElements.of(ship(LEO, Math.sqrt(MU / LEO)), earth());
        assertEquals(0.0, orbit.getInclination(), 1e-12);
        assertEquals(1.0, orbit.getNormal().getZ(), 1e-12);
    }

    @Test
    public void tiltedOrbitTest() {
        double tilt = Math.toRadians(51.6);
        Body ship = new Body("ISS", 1000, new Vector3D(LEO, 0),
                new Vector3D(0, Math.sqrt(MU / LEO)).rotateAbout(Vector3D.UNIT_X, tilt));
        OrbitalElements orbit = OrbitalElements.of(ship, earth());
        assertEquals(tilt, orbit.getInclination(), 1e-12);
        // the tilt doesn't change the shape
        assertEquals(0.0, orbit.getEccentricity(), 1e-12);
        assertEquals(LEO, orbit.getSemiMajorAxis(), 1e-3);
        assertEquals(LEO, orbit.getPeriapsis(), 1e-3);
        assertEquals(0.0, orbit.getNormal().dot(ship.getVelocity()), 1e-9);
        assertEquals(0.0, OrbitalElements.orbitNormal(ship, earth()).angle(orbit.getNormal()), 1e-12);
    }

    @Test
    public void backwardsOrbitIsTiltedPastNinetyDegreesTest() {
        OrbitalElements orbit = OrbitalElements.of(ship(LEO, -Math.sqrt(MU / LEO)), earth());
        assertEquals(Math.PI, orbit.getInclination(), 1e-12);
    }
}
