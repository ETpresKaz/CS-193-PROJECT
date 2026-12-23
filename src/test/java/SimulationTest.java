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
        earth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector3D(0, 0), new Vector3D(0, 0),
                Constants.EARTH_RADIUS);
        double orbitalVelocity = Math.sqrt(G * Constants.EARTH_MASS / ORBIT_RADIUS);
        ship = new Spacecraft("Ship", 1000, new Vector3D(ORBIT_RADIUS, 0), new Vector3D(0, orbitalVelocity));
        simulation = new Simulation(earth, ship, TIME_STEP);
    }

    @Test
    public void constructorInitialStateTest() {
        assertFalse(simulation.isRunning());
        assertEquals(0.0, simulation.getSimulationTime());
        assertSame(earth, simulation.getCentralBody());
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
        Vector3D position = ship.getPosition();
        Vector3D velocity = ship.getVelocity();
        simulation.update();
        assertEquals(0.0, simulation.getSimulationTime());
        assertSame(position, ship.getPosition());
        assertSame(velocity, ship.getVelocity());
    }

    @Test
    public void updateWhileRunningMovesShipTest() {
        Vector3D before = ship.getPosition();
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
        Vector3D pausedPosition = ship.getPosition();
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
        // ships split a long step into shorter ones, so a 10 s step lands closer to a
        // finely stepped reference (0.01 s steps) than one plain 10 s verlet step does
        Spacecraft fine = new Spacecraft("Fine", ship.getMass(), ship.getPosition(), ship.getVelocity());
        Spacecraft coarse = new Spacecraft("Coarse", ship.getMass(), ship.getPosition(), ship.getVelocity());
        PhysicsEngine engine = new PhysicsEngine();

        simulation.start();
        for (int i = 0; i < 10; i++) {
            simulation.update();
            for (int j = 0; j < 1000; j++) {
                engine.update(earth, fine, TIME_STEP / 1000);
            }
            engine.update(earth, coarse, TIME_STEP);
        }

        double error = ship.getPosition().distanceTo(fine.getPosition());
        // verlet's step error: about 11 m after 100 s with ~9 s steps in low orbit
        assertTrue(error < 15, "within 15 m of the fine path, was " + error);
        assertTrue(error < coarse.getPosition().distanceTo(fine.getPosition()));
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
                new Vector3D(0, Constants.MOON_ORBIT_RADIUS), new Vector3D(0, 0), Constants.MOON_RADIUS);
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
                new Vector3D(0, Constants.MOON_ORBIT_RADIUS), new Vector3D(0, 0), Constants.MOON_RADIUS);
        // ship 50,000 km below the Moon (inside its sphere of influence), falling toward it
        Spacecraft nearMoon = new Spacecraft("Ship", 1000, new Vector3D(0, Constants.MOON_ORBIT_RADIUS - 5e7), new Vector3D(0, 0));
        Simulation sim = new Simulation(java.util.List.of(earth, moon), nearMoon, TIME_STEP);
        assertSame(moon, sim.getReferenceBody());

        // ship 80,000 km below the Moon is outside, so it belongs to Earth
        Spacecraft farFromMoon = new Spacecraft("Ship", 1000, new Vector3D(0, Constants.MOON_ORBIT_RADIUS - 8e7), new Vector3D(0, 0));
        Simulation sim2 = new Simulation(java.util.List.of(earth, moon), farFromMoon, TIME_STEP);
        assertSame(earth, sim2.getReferenceBody());
    }

    @Test
    public void crossingIntoSphereOfInfluenceClearsTrailTest() {
        CelestialBody moon = new CelestialBody("Moon", Constants.MOON_MASS,
                new Vector3D(0, Constants.MOON_ORBIT_RADIUS), new Vector3D(0, 0), Constants.MOON_RADIUS);
        double soi = Simulation.sphereOfInfluenceRadius(moon, earth);
        // just outside the boundary, moving quickly toward the Moon
        Spacecraft ship2 = new Spacecraft("Ship", 1000, new Vector3D(0, Constants.MOON_ORBIT_RADIUS - soi - 5_000),
                new Vector3D(0, 2000));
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
        Spacecraft falling = new Spacecraft("Ship", 1000, new Vector3D(Constants.EARTH_RADIUS + 1000, 0), new Vector3D(-1000, 0));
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
                new Vector3D(0, Constants.MOON_ORBIT_RADIUS), new Vector3D(0, 0), Constants.MOON_RADIUS);
        Simulation twoBodies = new Simulation(java.util.List.of(earth, moon), ship, TIME_STEP);
        assertSame(earth, twoBodies.getCentralBody());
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
                new Vector3D(2 * ORBIT_RADIUS, 0), new Vector3D(0, 0), Constants.MOON_RADIUS);
        Spacecraft withMoon = new Spacecraft("A", 1000, new Vector3D(ORBIT_RADIUS, 0), new Vector3D(0, 0));
        Spacecraft withoutMoon = new Spacecraft("B", 1000, new Vector3D(ORBIT_RADIUS, 0), new Vector3D(0, 0));
        CelestialBody earth2 = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector3D(0, 0), new Vector3D(0, 0),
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

    // ---------- generalized bodies ----------

    @Test
    public void bodyWithoutParentOrbitsCentralBodyTest() {
        CelestialBody moon = new CelestialBody("Moon", Constants.MOON_MASS,
                new Vector3D(0, Constants.MOON_ORBIT_RADIUS), new Vector3D(0, 0), Constants.MOON_RADIUS);
        Simulation sim = new Simulation(java.util.List.of(earth, moon), ship, TIME_STEP);
        assertSame(earth, sim.getParent(moon));
        assertNull(sim.getParent(earth));
        assertSame(moon, sim.getBody("Moon"));
        assertNull(sim.getBody("Mars"));
        assertEquals(java.util.List.of(moon), sim.getChildren(earth));
        assertTrue(sim.getChildren(moon).isEmpty());
        assertEquals(Double.POSITIVE_INFINITY, sim.sphereOfInfluenceRadius(earth));
        assertEquals(Simulation.sphereOfInfluenceRadius(moon, earth), sim.sphereOfInfluenceRadius(moon));
    }

    @Test
    public void inCircularOrbitTest() {
        CelestialBody moon = CelestialBody.inCircularOrbit("Moon", Constants.MOON_MASS, Constants.MOON_RADIUS,
                earth, Constants.MOON_ORBIT_RADIUS, Math.PI / 2);
        assertSame(earth, moon.getParent());
        assertEquals(0.0, moon.getPosition().getX(), 1e-6);
        assertEquals(Constants.MOON_ORBIT_RADIUS, moon.getPosition().getY(), 1e-6);
        double speed = Math.sqrt(G * (Constants.EARTH_MASS + Constants.MOON_MASS) / Constants.MOON_ORBIT_RADIUS);
        // counterclockwise: at the top of the orbit it moves in -x
        assertEquals(-speed, moon.getVelocity().getX(), 1e-9);
        assertEquals(0.0, moon.getVelocity().getY(), 1e-9);
        assertThrows(IllegalArgumentException.class,
                () -> CelestialBody.inCircularOrbit("X", 1, 1, null, 1, 0));
        assertThrows(IllegalArgumentException.class,
                () -> CelestialBody.inCircularOrbit("X", 1, 1, earth, 0, 0));
    }

    /**
     * Earth, the Moon, and a made-up far planet with its own moon, to check the
     * hierarchy works below the first level.
     */
    private static Simulation nestedSystem(Spacecraft ship) {
        CelestialBody home = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector3D(0, 0), new Vector3D(0, 0),
                Constants.EARTH_RADIUS);
        CelestialBody moon = CelestialBody.inCircularOrbit("Moon", Constants.MOON_MASS, Constants.MOON_RADIUS,
                home, Constants.MOON_ORBIT_RADIUS, Math.PI / 2);
        CelestialBody planet = CelestialBody.inCircularOrbit("Planet", Constants.EARTH_MASS / 10, 3e6,
                home, 5e9, 0);
        CelestialBody planetMoon = CelestialBody.inCircularOrbit("Planet Moon", Constants.MOON_MASS / 10, 5e5,
                planet, 2e7, 0);
        return new Simulation(java.util.List.of(home, moon, planet, planetMoon), ship, 10.0);
    }

    @Test
    public void nestedSpheresOfInfluenceTest() {
        // 1,000 km above the far planet's moon: inside both its SOI and the planet's
        Spacecraft nearPlanetMoon = new Spacecraft("Ship", 1000, new Vector3D(5e9 + 2e7 + 1.5e6, 0), new Vector3D(0, 0));
        Simulation sim = nestedSystem(nearPlanetMoon);
        CelestialBody planet = sim.getBody("Planet");
        CelestialBody planetMoon = sim.getBody("Planet Moon");
        assertSame(planet, sim.getParent(planetMoon));
        assertEquals(java.util.List.of(planetMoon), sim.getChildren(planet));
        assertSame(planetMoon, sim.getReferenceBody());
        // the moon's sphere of influence is measured against its own planet, not Earth
        assertEquals(Simulation.sphereOfInfluenceRadius(planetMoon, planet), sim.sphereOfInfluenceRadius(planetMoon));

        // 1,000,000 km from the far planet: only inside the planet's SOI
        Spacecraft nearPlanet = new Spacecraft("Ship", 1000, new Vector3D(5e9 - 1e8, 0), new Vector3D(0, 0));
        Simulation sim2 = nestedSystem(nearPlanet);
        assertSame(sim2.getBody("Planet"), sim2.getReferenceBody());
    }

    @Test
    public void nestedMoonKeepsOrbitingItsPlanetTest() {
        Spacecraft farAway = new Spacecraft("Ship", 1000, new Vector3D(-5e9, 0), new Vector3D(0, 0));
        Simulation sim = nestedSystem(farAway);
        CelestialBody planet = sim.getBody("Planet");
        CelestialBody planetMoon = sim.getBody("Planet Moon");
        sim.start();
        // about 4 days, more than a full orbit of the planet's moon
        for (int i = 0; i < 40_000; i++) {
            sim.update();
            assertEquals(2e7, planetMoon.getPosition().distanceTo(planet.getPosition()), 1e5);
        }
        assertTrue(sim.getBodyTrail(planetMoon).size() > 10);
    }

    @Test
    public void invalidHierarchyTest() {
        CelestialBody outsider = new CelestialBody("Outsider", 1e20, new Vector3D(1e9, 0), new Vector3D(0, 0), 1e5);
        CelestialBody orphan = new CelestialBody("Orphan", 1e18, new Vector3D(1e9, 1e7), new Vector3D(0, 0), 1e4, outsider);
        // parent missing from the list
        assertThrows(IllegalArgumentException.class, () -> new Simulation(java.util.List.of(earth, orphan), ship, 1.0));
        // central body with a parent
        assertThrows(IllegalArgumentException.class, () -> new Simulation(java.util.List.of(orphan, outsider), ship, 1.0));
        // duplicate names and duplicate bodies
        CelestialBody earthTwin = new CelestialBody("Earth", 1e20, new Vector3D(1e9, 0), new Vector3D(0, 0), 1e5);
        assertThrows(IllegalArgumentException.class, () -> new Simulation(java.util.List.of(earth, earthTwin), ship, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new Simulation(java.util.List.of(earth, outsider, outsider), ship, 1.0));
        assertThrows(IllegalArgumentException.class, () -> simulation.getParent(outsider));
    }

    // ---------- multiple ships ----------

    private Spacecraft lowOrbitShip(String name, double angle) {
        return Scenarios.shipInCircularOrbit(name, earth, ORBIT_RADIUS - Constants.EARTH_RADIUS, angle);
    }

    @Test
    public void multipleShipsTest() {
        Spacecraft a = lowOrbitShip("A", 0);
        Spacecraft b = lowOrbitShip("B", Math.PI);
        Simulation sim = new Simulation(java.util.List.of(earth), java.util.List.of(a, b), TIME_STEP);
        assertEquals(java.util.List.of(a, b), sim.getShips());
        assertSame(a, sim.getShip());
        assertEquals(java.util.List.of(earth, a, b), sim.getAllBodies());
        assertSame(earth, sim.getReferenceBody(b));
        assertThrows(IllegalArgumentException.class, () -> sim.getReferenceBody(ship));
        assertThrows(IllegalArgumentException.class,
                () -> new Simulation(java.util.List.of(earth), java.util.List.of(a, a), TIME_STEP));
        // no ships is allowed: they can be added later
        assertTrue(new Simulation(java.util.List.of(earth), java.util.List.of(), TIME_STEP).getShips().isEmpty());
    }

    @Test
    public void shipsBurnIndependentlyTest() {
        Spacecraft a = lowOrbitShip("A", 0);
        Spacecraft b = lowOrbitShip("B", Math.PI);
        Simulation sim = new Simulation(java.util.List.of(earth), java.util.List.of(a, b), TIME_STEP);
        a.setBurnMode(BurnMode.PROGRADE);
        sim.start();
        for (int i = 0; i < 10; i++) {
            sim.update();
        }
        assertEquals(Spacecraft.THRUST_ACCELERATION * 10 * TIME_STEP, a.getTotalDeltaV(), 1e-9);
        assertEquals(0.0, b.getTotalDeltaV());
        // A sped up, B is still on its circular orbit
        assertTrue(OrbitalElements.of(a, earth).getEccentricity() > 0.05);
        assertEquals(0.0, OrbitalElements.of(b, earth).getEccentricity(), 1e-3);
        assertTrue(sim.getShipTrail(a).size() > 1);
        assertTrue(sim.getShipTrail(b).size() > 1);
    }

    @Test
    public void oneShipCrashingLeavesOthersFlyingTest() {
        Spacecraft falling = new Spacecraft("Falling", 1000, new Vector3D(Constants.EARTH_RADIUS + 1000, 0), new Vector3D(-1000, 0));
        Spacecraft orbiting = lowOrbitShip("Orbiting", Math.PI);
        Simulation sim = new Simulation(java.util.List.of(earth), java.util.List.of(falling, orbiting), TIME_STEP);
        sim.start();
        sim.update();
        assertTrue(sim.hasCrashed(falling));
        assertSame(earth, sim.getCrashedInto(falling));
        assertFalse(sim.hasCrashed(orbiting));
        assertFalse(sim.allShipsCrashed());
        assertTrue(sim.isRunning(), "Other ships keep flying");
        // the wreck rests on the surface and stays there
        assertEquals(Constants.EARTH_RADIUS, falling.getPosition().distanceTo(earth.getPosition()), 1e-6);
        Vector3D orbitingBefore = orbiting.getPosition();
        for (int i = 0; i < 10; i++) {
            sim.update();
        }
        assertEquals(Constants.EARTH_RADIUS, falling.getPosition().distanceTo(earth.getPosition()), 1e-6);
        assertTrue(orbiting.getPosition().distanceTo(orbitingBefore) > 0);
        assertEquals(11 * TIME_STEP, sim.getSimulationTime(), 1e-9);
    }

    @Test
    public void wreckRidesAlongWithMoonTest() {
        Simulation sim = Scenarios.fleet(1.0);
        Spacecraft lunarShip = sim.getShips().get(3);
        CelestialBody moon = sim.getBody("Moon");
        // drop it onto the Moon
        lunarShip.setVelocity(moon.getVelocity().add(
                moon.getPosition().subtract(lunarShip.getPosition()).normalize().scale(2000)));
        sim.start();
        for (int i = 0; i < 1000 && !sim.hasCrashed(lunarShip); i++) {
            sim.update();
        }
        assertSame(moon, sim.getCrashedInto(lunarShip));
        Vector3D offset = lunarShip.getPosition().subtract(moon.getPosition());
        for (int i = 0; i < 10_000; i++) {
            sim.update();
        }
        // the Moon moved a long way but the wreck is still at the same spot on it
        assertEquals(0.0, lunarShip.getPosition().subtract(moon.getPosition()).distanceTo(offset), 1e-3);
    }

    // ---------- adding ships while running ----------

    @Test
    public void addShipTest() {
        simulation.start();
        simulation.update();
        Spacecraft late = lowOrbitShip("Late", Math.PI);
        simulation.addShip(late);
        assertEquals(java.util.List.of(ship, late), simulation.getShips());
        assertEquals(java.util.List.of(earth, ship, late), simulation.getAllBodies());
        assertSame(earth, simulation.getReferenceBody(late));
        assertSame(late, simulation.getShip("Late"));
        assertNull(simulation.getShip("Nobody"));
        simulation.update();
        assertTrue(simulation.getShipTrail(late).size() >= 1);
        // the name must be new, and the same ship can't be added twice
        assertThrows(IllegalArgumentException.class, () -> simulation.addShip(late));
        assertThrows(IllegalArgumentException.class, () -> simulation.addShip(lowOrbitShip("Late", 0)));
        assertThrows(IllegalArgumentException.class, () -> simulation.addShip(lowOrbitShip("Earth", 0)));
        assertThrows(IllegalArgumentException.class, () -> simulation.addShip(null));
        assertThrows(UnsupportedOperationException.class, () -> simulation.getShips().clear());
    }

    @Test
    public void noShipsTest() {
        Simulation empty = new Simulation(java.util.List.of(earth), java.util.List.of(), TIME_STEP);
        assertThrows(IllegalStateException.class, empty::getShip);
        assertFalse(empty.allShipsCrashed());
        empty.start();
        empty.update();
        assertTrue(empty.isRunning());
        assertEquals(TIME_STEP, empty.getSimulationTime(), 1e-12);
    }

    @Test
    public void relaunchClearsCrashTest() {
        Spacecraft falling = new Spacecraft("Falling", 1000, new Vector3D(Constants.EARTH_RADIUS + 1000, 0), new Vector3D(-1000, 0));
        Simulation sim = new Simulation(earth, falling, TIME_STEP);
        sim.start();
        sim.update();
        assertTrue(sim.hasCrashed(falling));
        assertFalse(sim.isRunning());
        Vector3D position = new Vector3D(ORBIT_RADIUS, 0);
        Vector3D velocity = new Vector3D(0, Math.sqrt(G * Constants.EARTH_MASS / ORBIT_RADIUS));
        sim.relaunch(falling, position, velocity);
        assertFalse(sim.hasCrashed(falling));
        assertNull(sim.getCrashedInto(falling));
        assertSame(position, falling.getPosition());
        assertEquals(1, sim.getShipTrail(falling).size());
        sim.start();
        assertTrue(sim.isRunning());
        for (int i = 0; i < 100; i++) {
            sim.update();
        }
        assertFalse(sim.hasCrashed(falling));
        assertEquals(ORBIT_RADIUS, falling.getPosition().magnitude(), 1000);
        assertThrows(IllegalArgumentException.class, () -> sim.relaunch(ship, position, velocity));
    }

    // ---------- ships take their own shorter steps ----------

    @Test
    public void lowOrbitHoldsWithLongStepsTest() {
        // a 300 s step is a twentieth of an orbit; the ship splits it up and stays on its orbit for a day
        simulation.setTimeStep(300);
        simulation.start();
        for (int i = 0; i < 288; i++) {
            simulation.update();
        }
        assertFalse(simulation.hasCrashed());
        assertEquals(ORBIT_RADIUS, ship.getPosition().distanceTo(earth.getPosition()), 1_000);
        assertEquals(86400, simulation.getSimulationTime(), 1e-6);
    }

    @Test
    public void crashInsideALongStepTest() {
        // falling straight down at 8 km/s from 100 km: it hits after about 12 s of a 300 s step
        Spacecraft falling = new Spacecraft("Falling", 1000, new Vector3D(Constants.EARTH_RADIUS + 100_000, 0),
                new Vector3D(-8_000, 0));
        Simulation sim = new Simulation(earth, falling, 300);
        sim.start();
        sim.update();
        assertTrue(sim.hasCrashed(falling));
        assertSame(earth, sim.getCrashedInto(falling));
        // the wreck sits on the surface on the side it came down, not through the other side
        assertEquals(Constants.EARTH_RADIUS, falling.getPosition().getX(), 1e-3);
    }
}
