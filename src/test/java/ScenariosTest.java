import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * ScenariosTest
 * JUnit 5 tests for Scenarios. Every scenario loads the same solar system;
 * these tests check the ships each one adds.
 * @author Ethan Kazenske
 * @version 2.0
 * @since 2026-11-27
 */
public class ScenariosTest {

    private static final double TIME_STEP = 0.1;

    private static Simulation[] allScenarios() {
        return new Simulation[] {
            Scenarios.lowOrbit(TIME_STEP), Scenarios.ellipticalOrbit(TIME_STEP), Scenarios.highOrbit(TIME_STEP),
            Scenarios.earthMoon(TIME_STEP), Scenarios.lunarOrbit(TIME_STEP), Scenarios.fleet(TIME_STEP)
        };
    }

    @Test
    public void everyScenarioHasTheSameWorldTest() {
        List<String> expected = World.loadDefault().stream().map(Body::getName).toList();
        for (Simulation simulation : allScenarios()) {
            assertEquals(expected, simulation.getCelestialBodies().stream().map(Body::getName).toList());
            assertEquals("Sun", simulation.getCentralBody().getName());
        }
    }

    @Test
    public void scenariosStartAtTimeZeroTest() {
        for (Simulation simulation : allScenarios()) {
            assertEquals(0.0, simulation.getSimulationTime());
            assertFalse(simulation.hasCrashed());
        }
    }

    @Test
    public void lowOrbitAltitudeTest() {
        Simulation simulation = Scenarios.lowOrbit(TIME_STEP);
        assertEquals(400_000, altitude(simulation), 1e-3);
        assertSame(simulation.getBody("Earth"), simulation.getReferenceBody());
    }

    @Test
    public void lowOrbitIsCircularSpeedTest() {
        Simulation simulation = Scenarios.lowOrbit(TIME_STEP);
        CelestialBody earth = simulation.getBody("Earth");
        double r = Constants.EARTH_RADIUS + 400_000;
        double expected = Math.sqrt(Constants.GRAVITATIONAL_CONSTANT * earth.getMass() / r);
        assertEquals(expected, relativeSpeed(simulation), 1e-6);
        assertTrue(OrbitalElements.of(simulation.getShip(), earth).getEccentricity() < 1e-9);
    }

    @Test
    public void ellipticalIsFasterThanLowOrbitTest() {
        assertEquals(1.15 * relativeSpeed(Scenarios.lowOrbit(TIME_STEP)),
                relativeSpeed(Scenarios.ellipticalOrbit(TIME_STEP)), 1e-6);
    }

    @Test
    public void highOrbitAltitudeTest() {
        assertEquals(10_000_000, altitude(Scenarios.highOrbit(TIME_STEP)), 1e-3);
    }

    @Test
    public void lunarOrbitShipOrbitsMoonTest() {
        Simulation simulation = Scenarios.lunarOrbit(TIME_STEP);
        CelestialBody moon = simulation.getBody("Moon");
        assertSame(moon, simulation.getReferenceBody());
        double altitude = simulation.getShip().getPosition().distanceTo(moon.getPosition()) - Constants.MOON_RADIUS;
        assertEquals(100_000, altitude, 1e-3);
    }

    @Test
    public void lunarOrbitStaysStableTest() {
        // one 100 km lunar orbit is about 2 hours; run a little over one
        Simulation simulation = Scenarios.lunarOrbit(TIME_STEP);
        CelestialBody moon = simulation.getBody("Moon");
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
    public void fleetHasSeveralShipsTest() {
        Simulation simulation = Scenarios.fleet(TIME_STEP);
        CelestialBody earth = simulation.getBody("Earth");
        CelestialBody moon = simulation.getBody("Moon");
        assertEquals(4, simulation.getShips().size());
        assertEquals(simulation.getCelestialBodies().size() + 4, simulation.getAllBodies().size());
        assertSame(earth, simulation.getReferenceBody(simulation.getShips().get(0)));
        assertSame(earth, simulation.getReferenceBody(simulation.getShips().get(2)));
        assertSame(moon, simulation.getReferenceBody(simulation.getShips().get(3)));
        // the two low orbit ships start on opposite sides of Earth
        Vector3D a = simulation.getShips().get(0).getPosition().subtract(earth.getPosition());
        Vector3D b = simulation.getShips().get(1).getPosition().subtract(earth.getPosition());
        assertEquals(0.0, a.add(b).magnitude(), 1e-3);
    }

    @Test
    public void fleetShipsAllStayInOrbitTest() {
        Simulation simulation = Scenarios.fleet(1.0);
        simulation.start();
        // a bit over one low orbit
        for (int i = 0; i < 6_000; i++) {
            simulation.update();
        }
        for (Spacecraft ship : simulation.getShips()) {
            assertFalse(simulation.hasCrashed(ship), ship.getName());
            CelestialBody reference = simulation.getReferenceBody(ship);
            OrbitalElements orbit = OrbitalElements.of(ship, reference);
            assertTrue(orbit.getEccentricity() < 0.01, ship.getName() + " e = " + orbit.getEccentricity());
        }
    }

    @Test
    public void scenariosAreIndependentTest() {
        Simulation first = Scenarios.lowOrbit(TIME_STEP);
        Simulation second = Scenarios.lowOrbit(TIME_STEP);
        assertNotSame(first.getShip(), second.getShip());
        assertNotSame(first.getBody("Earth"), second.getBody("Earth"));
        first.start();
        first.update();
        assertNotEquals(first.getShip().getPosition().getY(), second.getShip().getPosition().getY());
    }

    private double altitude(Simulation simulation) {
        double distance = simulation.getShip().getPosition().distanceTo(simulation.getBody("Earth").getPosition());
        return distance - Constants.EARTH_RADIUS;
    }

    private double relativeSpeed(Simulation simulation) {
        return simulation.getShip().getVelocity().subtract(simulation.getBody("Earth").getVelocity()).magnitude();
    }

    // ---------- ships S1 to S5 (keys 1 to 5) ----------

    @Test
    public void solarSystemStartsWithNoShipsTest() {
        Simulation simulation = Scenarios.solarSystem(TIME_STEP);
        assertTrue(simulation.getShips().isEmpty());
        assertEquals(simulation.getCelestialBodies().size(), simulation.getAllBodies().size());
        simulation.start();
        simulation.update();
        assertTrue(simulation.isRunning(), "a world with no ships keeps running");
    }

    @Test
    public void launchShipsTest() {
        Simulation simulation = Scenarios.solarSystem(TIME_STEP);
        CelestialBody earth = simulation.getBody("Earth");
        double previousAltitude = 0;
        for (int n = 1; n <= 5; n++) {
            Spacecraft ship = Scenarios.launchShip(simulation, n);
            assertEquals("S" + n, ship.getName());
            assertSame(ship, simulation.getShip("S" + n));
            assertSame(earth, simulation.getReferenceBody(ship));
            OrbitalElements orbit = OrbitalElements.of(ship, earth);
            double altitude = orbit.getRadius() - earth.getRadius();
            assertEquals(Scenarios.SHIP_ALTITUDES[n - 1], altitude, 1e-3);
            assertTrue(altitude > previousAltitude, "higher number, higher orbit");
            assertTrue(orbit.getEccentricity() < 1e-9);
            previousAltitude = altitude;
        }
        assertEquals(5, simulation.getShips().size());
        assertEquals(List.of("S1", "S2", "S3", "S4", "S5"), simulation.getShips().stream().map(Body::getName).toList());
        assertThrows(IllegalArgumentException.class, () -> Scenarios.launchShip(simulation, 0));
        assertThrows(IllegalArgumentException.class, () -> Scenarios.launchShip(simulation, 6));
        assertEquals("S5", Scenarios.shipName(5));
    }

    @Test
    public void launchingAgainReturnsTheShipTest() {
        Simulation simulation = Scenarios.solarSystem(1.0);
        CelestialBody earth = simulation.getBody("Earth");
        Spacecraft s2 = Scenarios.launchShip(simulation, 2);
        simulation.start();
        // kill most of its speed (10 m/s^2 out-pushes gravity up there, so stop burning) and let it fall
        s2.setBurnMode(BurnMode.RETROGRADE);
        for (int i = 0; i < 600; i++) {
            simulation.update();
        }
        s2.setBurnMode(BurnMode.NONE);
        for (int i = 0; i < 20_000 && !simulation.hasCrashed(s2); i++) {
            simulation.update();
        }
        assertTrue(simulation.hasCrashed(s2));
        assertFalse(simulation.isRunning(), "its only ship crashed");
        assertTrue(s2.getTotalDeltaV() > 0);

        Spacecraft again = Scenarios.launchShip(simulation, 2);
        assertSame(s2, again, "the same ship comes back, not a copy");
        assertEquals(1, simulation.getShips().size());
        assertFalse(simulation.hasCrashed(s2));
        assertEquals(0.0, s2.getTotalDeltaV());
        assertEquals(BurnMode.NONE, s2.getBurnMode());
        assertEquals(Scenarios.SHIP_ALTITUDES[1], s2.getPosition().distanceTo(earth.getPosition()) - earth.getRadius(), 1e-3);
        simulation.start();
        assertTrue(simulation.isRunning());
        simulation.update();
        assertFalse(simulation.hasCrashed(s2));
    }

    // ---------- 3D ----------

    @Test
    public void shipsOrbitInTheirBodysPlaneTest() {
        // around Rhea the ship starts in Saturn's equator, the plane Rhea orbits in, going the same way round
        Simulation simulation = Scenarios.solarSystem(1.0);
        CelestialBody rhea = simulation.getBody("Rhea");
        Spacecraft ship = Scenarios.shipInCircularOrbit("Rhea ship", rhea, 100_000, 1.0);
        Vector3D shipPlane = OrbitalElements.orbitNormal(ship, rhea);
        Vector3D rheaPlane = OrbitalElements.orbitNormal(rhea, simulation.getBody("Saturn"));
        assertEquals(0.0, shipPlane.angle(rheaPlane), 1e-9);
        assertEquals(Math.toRadians(28.05), shipPlane.angle(Vector3D.UNIT_Z), Math.toRadians(0.1));
        OrbitalElements orbit = OrbitalElements.of(ship, rhea);
        assertEquals(0.0, orbit.getEccentricity(), 1e-9);
        assertEquals(rhea.getRadius() + 100_000, orbit.getSemiMajorAxis(), 1e-3);
    }

    @Test
    public void shipsAroundTritonGoItsWayRoundTest() {
        Simulation simulation = Scenarios.solarSystem(1.0);
        CelestialBody triton = simulation.getBody("Triton");
        Spacecraft ship = Scenarios.shipInCircularOrbit("Triton ship", triton, 100_000, 0);
        // Triton orbits Neptune backwards, and so does a ship launched round it
        assertTrue(OrbitalElements.of(ship, triton).getInclination() > Math.PI / 2);
    }

    @Test
    public void shipsAroundEarthStayInTheEclipticTest() {
        Simulation simulation = Scenarios.solarSystem(1.0);
        Spacecraft ship = Scenarios.launchShip(simulation, 1);
        assertEquals(0.0, OrbitalElements.of(ship, simulation.getBody("Earth")).getInclination(), Math.toRadians(0.01));
    }
}
