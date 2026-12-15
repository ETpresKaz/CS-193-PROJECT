import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * ScenariosTest
 * JUnit 5 tests for Scenarios
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-11-27
 */
public class ScenariosTest {

    private static final double TIME_STEP = 0.1;

    @Test
    public void earthMoonHasTwoCelestialBodiesTest() {
        Simulation simulation = Scenarios.earthMoon(TIME_STEP);
        assertEquals(2, simulation.getCelestialBodies().size());
        assertEquals("Earth", simulation.getEarth().getName());
        CelestialBody moon = simulation.getCelestialBodies().get(1);
        assertEquals("Moon", moon.getName());
        assertEquals(Constants.MOON_ORBIT_RADIUS, moon.getPosition().distanceTo(simulation.getEarth().getPosition()), 1e-6);
        assertEquals(400_000, altitude(simulation), 1e-6);
    }

    @Test
    public void earthMoonHasZeroMomentumTest() {
        Simulation simulation = Scenarios.earthMoon(TIME_STEP);
        Vector2D momentum = totalMomentum(simulation);
        // individual momenta are ~7.5e25 kg m/s, so this is zero to rounding error
        assertEquals(0.0, momentum.magnitude(), 1e12);
        assertTrue(simulation.getEarth().getVelocity().magnitude() > 10, "Earth should wobble around the barycenter");
    }

    @Test
    public void earthMoonConservesMomentumTest() {
        Simulation simulation = Scenarios.earthMoon(60.0);
        Vector2D barycenterStart = barycenter(simulation);
        simulation.start();
        for (int i = 0; i < 10_000; i++) {
            simulation.update();
        }
        assertEquals(0.0, totalMomentum(simulation).magnitude(), 1e12);
        // barycenter should not drift (about a week of simulated time)
        assertEquals(0.0, barycenter(simulation).distanceTo(barycenterStart), 1.0);
    }

    @Test
    public void moonCompletesOrbitTest() {
        Simulation simulation = Scenarios.earthMoon(60.0);
        CelestialBody earth = simulation.getEarth();
        CelestialBody moon = simulation.getCelestialBodies().get(1);
        Vector2D startOffset = moon.getPosition().subtract(earth.getPosition());
        double mu = Constants.GRAVITATIONAL_CONSTANT * (Constants.EARTH_MASS + Constants.MOON_MASS);
        double period = 2 * Math.PI * Math.sqrt(Math.pow(Constants.MOON_ORBIT_RADIUS, 3) / mu); // ~27.3 days
        simulation.start();
        int steps = (int) Math.round(period / 60.0);
        for (int i = 0; i < steps; i++) {
            simulation.update();
            double distance = moon.getPosition().distanceTo(earth.getPosition());
            assertEquals(Constants.MOON_ORBIT_RADIUS, distance, 1_000_000, "Moon orbit should stay circular");
        }
        Vector2D endOffset = moon.getPosition().subtract(earth.getPosition());
        // back near where it started (within 0.5% of the orbit radius)
        assertEquals(0.0, endOffset.distanceTo(startOffset), 0.005 * Constants.MOON_ORBIT_RADIUS);
    }

    private Vector2D totalMomentum(Simulation simulation) {
        Vector2D total = new Vector2D(0, 0);
        for (Body body : simulation.getAllBodies()) {
            total = total.add(body.getVelocity().scale(body.getMass()));
        }
        return total;
    }

    private Vector2D barycenter(Simulation simulation) {
        Vector2D weighted = new Vector2D(0, 0);
        double mass = 0;
        for (Body body : simulation.getAllBodies()) {
            weighted = weighted.add(body.getPosition().scale(body.getMass()));
            mass += body.getMass();
        }
        return weighted.scale(1.0 / mass);
    }

    @Test
    public void earthMoonShipOrbitsEarthTest() {
        Simulation simulation = Scenarios.earthMoon(TIME_STEP);
        assertSame(simulation.getEarth(), simulation.getReferenceBody());
    }

    @Test
    public void lunarOrbitShipOrbitsMoonTest() {
        Simulation simulation = Scenarios.lunarOrbit(TIME_STEP);
        CelestialBody moon = simulation.getCelestialBodies().get(1);
        assertSame(moon, simulation.getReferenceBody());
        double altitude = simulation.getShip().getPosition().distanceTo(moon.getPosition()) - Constants.MOON_RADIUS;
        assertEquals(100_000, altitude, 1e-6);
        assertEquals(0.0, totalMomentum(simulation).magnitude(), 1e12);
    }

    @Test
    public void lunarOrbitStaysStableTest() {
        // one 100 km lunar orbit is about 2 hours; run a little over one
        Simulation simulation = Scenarios.lunarOrbit(TIME_STEP);
        CelestialBody moon = simulation.getCelestialBodies().get(1);
        simulation.start();
        for (int i = 0; i < 80_000; i++) {
            simulation.update();
            double altitude = simulation.getShip().getPosition().distanceTo(moon.getPosition()) - Constants.MOON_RADIUS;
            assertEquals(100_000, altitude, 20_000, "Lunar orbit should stay near 100 km");
        }
        assertFalse(simulation.hasCrashed());
        assertSame(moon, simulation.getReferenceBody());
    }

    @Test
    public void moonHasTrailTest() {
        Simulation simulation = Scenarios.earthMoon(60.0);
        CelestialBody moon = simulation.getCelestialBodies().get(1);
        simulation.start();
        for (int i = 0; i < 1000; i++) {
            simulation.update();
        }
        assertTrue(simulation.getBodyTrail(moon).size() > 1);
    }

    @Test
    public void scenariosStartAtTimeZeroTest() {
        assertEquals(0.0, Scenarios.lowOrbit(TIME_STEP).getSimulationTime());
        assertEquals(0.0, Scenarios.ellipticalOrbit(TIME_STEP).getSimulationTime());
        assertEquals(0.0, Scenarios.highOrbit(TIME_STEP).getSimulationTime());
    }

    @Test
    public void scenariosAreNotNullTest() {
        assertNotNull(Scenarios.lowOrbit(TIME_STEP));
        assertNotNull(Scenarios.ellipticalOrbit(TIME_STEP));
        assertNotNull(Scenarios.highOrbit(TIME_STEP));
    }

    @Test
    public void lowOrbitAltitudeTest() {
        Simulation simulation = Scenarios.lowOrbit(TIME_STEP);
        assertEquals(400_000, altitude(simulation), 1e-6);
    }

    @Test
    public void lowOrbitIsCircularSpeedTest() {
        Simulation simulation = Scenarios.lowOrbit(TIME_STEP);
        double r = Constants.EARTH_RADIUS + 400_000;
        double expected = Math.sqrt(Constants.GRAVITATIONAL_CONSTANT * Constants.EARTH_MASS / r);
        assertEquals(expected, simulation.getShip().getVelocity().magnitude(), 1e-6);
    }

    @Test
    public void ellipticalIsFasterThanLowOrbitTest() {
        double lowSpeed = Scenarios.lowOrbit(TIME_STEP).getShip().getVelocity().magnitude();
        double ellipticalSpeed = Scenarios.ellipticalOrbit(TIME_STEP).getShip().getVelocity().magnitude();
        assertTrue(ellipticalSpeed > lowSpeed);
    }

    @Test
    public void highOrbitAltitudeTest() {
        Simulation simulation = Scenarios.highOrbit(TIME_STEP);
        assertEquals(10_000_000, altitude(simulation), 1e-6);
    }

    @Test
    public void scenariosAreIndependentTest() {
        Simulation first = Scenarios.lowOrbit(TIME_STEP);
        Simulation second = Scenarios.lowOrbit(TIME_STEP);
        assertNotSame(first.getShip(), second.getShip());
        first.start();
        first.update();
        assertNotEquals(first.getShip().getPosition().getY(), second.getShip().getPosition().getY());
    }

    private double altitude(Simulation simulation) {
        double distance = simulation.getShip().getPosition().distanceTo(simulation.getEarth().getPosition());
        return distance - Constants.EARTH_RADIUS;
    }
}
