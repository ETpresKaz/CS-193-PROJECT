import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * SimulationTest
 * JUnit 5 tests for Simulation
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-11-23
 */
public class SimulationTest {

    private static final double G = Constants.GRAVITATIONAL_CONSTANT;
    private static final double ORBIT_RADIUS = 6_771_000.0;
    // deliberately not 1.0 so the tests prove the time step passed in is actually used
    private static final double TIME_STEP = 10.0;

    private CelestialBody earth;
    private Spacecraft ship;
    private Simulation simulation;

    @BeforeEach
    public void setUp() {
        earth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector2D(0, 0), new Vector2D(0, 0),
                Constants.EARTH_RADIUS);
        double orbitalVelocity = Math.sqrt(G * Constants.EARTH_MASS / ORBIT_RADIUS);
        ship = new Spacecraft("Ship", 1000, new Vector2D(ORBIT_RADIUS, 0), new Vector2D(0, orbitalVelocity));
        simulation = new Simulation(earth, ship, TIME_STEP);
    }

    @Test
    public void constructorInitialStateTest() {
        assertFalse(simulation.isRunning());
        assertEquals(0.0, simulation.getSimulationTime());
        assertSame(earth, simulation.getEarth());
        assertSame(ship, simulation.getShip());
    }

    @Test
    public void nullEarthTest() {
        assertThrows(IllegalArgumentException.class, () -> new Simulation((CelestialBody) null, ship, TIME_STEP));
    }

    @Test
    public void nullShipTest() {
        assertThrows(IllegalArgumentException.class, () -> new Simulation(earth, null, TIME_STEP));
    }

    @Test
    public void zeroTimeStepTest() {
        assertThrows(IllegalArgumentException.class, () -> new Simulation(earth, ship, 0.0));
    }

    @Test
    public void negativeTimeStepTest() {
        assertThrows(IllegalArgumentException.class, () -> new Simulation(earth, ship, -1.0));
    }

    @Test
    public void startTest() {
        simulation.start();
        assertTrue(simulation.isRunning());
    }

    @Test
    public void pauseTest() {
        simulation.start();
        simulation.pause();
        assertFalse(simulation.isRunning());
    }

    @Test
    public void startTwiceStaysRunningTest() {
        simulation.start();
        simulation.start();
        assertTrue(simulation.isRunning());
    }

    @Test
    public void updateWhilePausedDoesNothingTest() {
        Vector2D position = ship.getPosition();
        Vector2D velocity = ship.getVelocity();
        simulation.update();
        assertEquals(0.0, simulation.getSimulationTime());
        assertSame(position, ship.getPosition());
        assertSame(velocity, ship.getVelocity());
    }

    @Test
    public void updateWhileRunningMovesShipTest() {
        Vector2D before = ship.getPosition();
        simulation.start();
        simulation.update();
        assertTrue(ship.getPosition().distanceTo(before) > 0, "Ship should have moved");
    }

    @Test
    public void updateAdvancesTimeTest() {
        simulation.start();
        simulation.update();
        assertEquals(TIME_STEP, simulation.getSimulationTime(), 1e-12);
        simulation.update();
        assertEquals(2 * TIME_STEP, simulation.getSimulationTime(), 1e-12);
    }

    @Test
    public void pauseStopsTimeTest() {
        simulation.start();
        for (int i = 0; i < 5; i++) {
            simulation.update();
        }
        simulation.pause();
        Vector2D pausedPosition = ship.getPosition();
        for (int i = 0; i < 5; i++) {
            simulation.update();
        }
        assertEquals(5 * TIME_STEP, simulation.getSimulationTime(), 1e-12);
        assertSame(pausedPosition, ship.getPosition());
    }

    @Test
    public void resumeAfterPauseTest() {
        simulation.start();
        simulation.update();
        simulation.pause();
        simulation.update();
        simulation.start();
        simulation.update();
        assertEquals(2 * TIME_STEP, simulation.getSimulationTime(), 1e-12);
    }

    @Test
    public void updateMatchesPhysicsEngineTest() {
        // a separate ship advanced directly by the engine should end up in the same place
        Spacecraft reference = new Spacecraft("Reference", ship.getMass(), ship.getPosition(), ship.getVelocity());
        PhysicsEngine engine = new PhysicsEngine();

        simulation.start();
        for (int i = 0; i < 10; i++) {
            simulation.update();
            engine.update(earth, reference, TIME_STEP);
        }

        assertEquals(reference.getPosition().getX(), ship.getPosition().getX(), 1e-9);
        assertEquals(reference.getPosition().getY(), ship.getPosition().getY(), 1e-9);
    }

    @Test
    public void earthBarelyMovesTest() {
        // Earth now feels the ship's pull too, but a 1000 kg ship moves it by a negligible amount
        simulation.start();
        for (int i = 0; i < 100; i++) {
            simulation.update();
        }
        assertEquals(0.0, earth.getPosition().magnitude(), 1e-9);
    }

    @Test
    public void sphereOfInfluenceOfMoonTest() {
        // the Moon's sphere of influence is about 66,000 km
        CelestialBody moon = new CelestialBody("Moon", Constants.MOON_MASS,
                new Vector2D(0, Constants.MOON_ORBIT_RADIUS), new Vector2D(0, 0), Constants.MOON_RADIUS);
        assertEquals(6.6e7, Simulation.sphereOfInfluenceRadius(moon, earth), 1e6);
        assertThrows(IllegalArgumentException.class, () -> Simulation.sphereOfInfluenceRadius(null, earth));
    }

    @Test
    public void referenceBodyIsEarthWithoutMoonTest() {
        assertSame(earth, simulation.getReferenceBody());
    }

    @Test
    public void referenceBodySwitchesToMoonInsideSphereOfInfluenceTest() {
        CelestialBody moon = new CelestialBody("Moon", Constants.MOON_MASS,
                new Vector2D(0, Constants.MOON_ORBIT_RADIUS), new Vector2D(0, 0), Constants.MOON_RADIUS);
        // ship 50,000 km below the Moon (inside its sphere of influence), falling toward it
        Spacecraft nearMoon = new Spacecraft("Ship", 1000, new Vector2D(0, Constants.MOON_ORBIT_RADIUS - 5e7), new Vector2D(0, 0));
        Simulation sim = new Simulation(java.util.List.of(earth, moon), nearMoon, TIME_STEP);
        assertSame(moon, sim.getReferenceBody());

        // ship 80,000 km below the Moon is outside, so it belongs to Earth
        Spacecraft farFromMoon = new Spacecraft("Ship", 1000, new Vector2D(0, Constants.MOON_ORBIT_RADIUS - 8e7), new Vector2D(0, 0));
        Simulation sim2 = new Simulation(java.util.List.of(earth, moon), farFromMoon, TIME_STEP);
        assertSame(earth, sim2.getReferenceBody());
    }

    @Test
    public void crossingIntoSphereOfInfluenceClearsTrailTest() {
        CelestialBody moon = new CelestialBody("Moon", Constants.MOON_MASS,
                new Vector2D(0, Constants.MOON_ORBIT_RADIUS), new Vector2D(0, 0), Constants.MOON_RADIUS);
        double soi = Simulation.sphereOfInfluenceRadius(moon, earth);
        // just outside the boundary, moving quickly toward the Moon
        Spacecraft ship2 = new Spacecraft("Ship", 1000, new Vector2D(0, Constants.MOON_ORBIT_RADIUS - soi - 5_000),
                new Vector2D(0, 2000));
        Simulation sim = new Simulation(java.util.List.of(earth, moon), ship2, TIME_STEP);
        assertSame(earth, sim.getReferenceBody());
        sim.start();
        for (int i = 0; i < 10 && sim.getReferenceBody() == earth; i++) {
            sim.update();
        }
        assertSame(moon, sim.getReferenceBody());
        assertEquals(1, sim.getShipTrail().size(), "Trail should restart relative to the Moon");
    }

    @Test
    public void crashStopsSimulationTest() {
        // ship 1 km above the surface, falling straight down at 1 km/s
        Spacecraft falling = new Spacecraft("Ship", 1000, new Vector2D(Constants.EARTH_RADIUS + 1000, 0), new Vector2D(-1000, 0));
        Simulation sim = new Simulation(earth, falling, TIME_STEP);
        assertFalse(sim.hasCrashed());
        sim.start();
        sim.update();
        assertTrue(sim.hasCrashed());
        assertSame(earth, sim.getCrashedInto());
        assertFalse(sim.isRunning());
        assertEquals(BurnMode.NONE, falling.getBurnMode());
        // a crashed simulation cannot be restarted
        sim.start();
        assertFalse(sim.isRunning());
    }

    @Test
    public void noCrashInStableOrbitTest() {
        simulation.start();
        for (int i = 0; i < 100; i++) {
            simulation.update();
        }
        assertFalse(simulation.hasCrashed());
        assertNull(simulation.getCrashedInto());
    }

    @Test
    public void setTimeStepTest() {
        simulation.setTimeStep(2.5);
        assertEquals(2.5, simulation.getTimeStep());
        simulation.start();
        simulation.update();
        assertEquals(2.5, simulation.getSimulationTime(), 1e-12);
        assertThrows(IllegalArgumentException.class, () -> simulation.setTimeStep(0));
        assertThrows(IllegalArgumentException.class, () -> simulation.setTimeStep(Double.NaN));
    }

    @Test
    public void shipTrailGrowsTest() {
        simulation.start();
        // 1000 s of a ~5500 s orbit, 1% spacing -> dozens of points
        for (int i = 0; i < 100; i++) {
            simulation.update();
        }
        assertTrue(simulation.getShipTrail().size() > 10);
        assertNull(simulation.getBodyTrail(earth), "The primary has no trail");
    }

    @Test
    public void bodyListsTest() {
        assertEquals(java.util.List.of(earth), simulation.getCelestialBodies());
        assertEquals(java.util.List.of(earth, ship), simulation.getAllBodies());
        assertThrows(UnsupportedOperationException.class, () -> simulation.getCelestialBodies().clear());
    }

    @Test
    public void multiBodyConstructorTest() {
        CelestialBody moon = new CelestialBody("Moon", Constants.MOON_MASS,
                new Vector2D(0, Constants.MOON_ORBIT_RADIUS), new Vector2D(0, 0), Constants.MOON_RADIUS);
        Simulation twoBodies = new Simulation(java.util.List.of(earth, moon), ship, TIME_STEP);
        assertSame(earth, twoBodies.getEarth());
        assertEquals(2, twoBodies.getCelestialBodies().size());
        assertEquals(3, twoBodies.getAllBodies().size());
    }

    @Test
    public void invalidBodyListTest() {
        assertThrows(IllegalArgumentException.class, () -> new Simulation(java.util.List.of(), ship, TIME_STEP));
        assertThrows(IllegalArgumentException.class,
                () -> new Simulation((java.util.List<CelestialBody>) null, ship, TIME_STEP));
    }

    @Test
    public void moonPullsShipTest() {
        // a ship sitting still between Earth and a nearby Moon is pulled less toward Earth than without the Moon
        CelestialBody moon = new CelestialBody("Moon", Constants.MOON_MASS,
                new Vector2D(2 * ORBIT_RADIUS, 0), new Vector2D(0, 0), Constants.MOON_RADIUS);
        Spacecraft withMoon = new Spacecraft("A", 1000, new Vector2D(ORBIT_RADIUS, 0), new Vector2D(0, 0));
        Spacecraft withoutMoon = new Spacecraft("B", 1000, new Vector2D(ORBIT_RADIUS, 0), new Vector2D(0, 0));
        CelestialBody earth2 = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector2D(0, 0), new Vector2D(0, 0),
                Constants.EARTH_RADIUS);
        Simulation a = new Simulation(java.util.List.of(earth, moon), withMoon, TIME_STEP);
        Simulation b = new Simulation(earth2, withoutMoon, TIME_STEP);
        a.start();
        b.start();
        a.update();
        b.update();
        assertTrue(withMoon.getPosition().getX() > withoutMoon.getPosition().getX());
    }

    @Test
    public void shipStaysInOrbitTest() {
        simulation.start();
        // ~2000 s of simulated time
        int steps = (int) (2000 / TIME_STEP);
        for (int i = 0; i < steps; i++) {
            simulation.update();
        }
        double radius = ship.getPosition().subtract(earth.getPosition()).magnitude();
        assertEquals(ORBIT_RADIUS, radius, 1000.0);
        assertTrue(radius > earth.getRadius(), "Ship should not crash into Earth");
    }
}
