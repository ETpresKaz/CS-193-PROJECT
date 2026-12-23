import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * InterplanetaryTransferTest class
 * Tests launch windows between planets and long-range path prediction.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */
public class InterplanetaryTransferTest {

    private static InterplanetaryTransfer.Window fromEarth(Simulation simulation, String target) {
        return InterplanetaryTransfer.findWindow(simulation, simulation.getBody("Earth"), simulation.getBody(target));
    }

    @Test
    public void earthToMarsTest() {
        Simulation simulation = Scenarios.solarSystem(60);
        InterplanetaryTransfer.Window window = fromEarth(simulation, "Mars");
        assertTrue(window.outward());
        // textbook (circular orbits): 259 days, Mars 44 degrees ahead, 2.9 km/s leftover; real orbits vary
        assertEquals(245, window.transferTime() / 86400, 30);
        assertEquals(44, Math.toDegrees(window.requiredPhase()), 8);
        assertEquals(2_900, window.vInfinityOut(), 800);
        assertEquals(2_650, window.vInfinityIn(), 800);
        // windows come about every 26 months
        assertEquals(780, window.synodicPeriod() / 86400, 150);
        assertTrue(window.departureTime() >= 0 && window.departureTime() < window.synodicPeriod() * 1.1);
        assertEquals(window.departureTime() + window.transferTime(), window.arrivalTime(), 1e-6);
    }

    @Test
    public void earthToVenusGoesInwardTest() {
        Simulation simulation = Scenarios.solarSystem(60);
        InterplanetaryTransfer.Window window = fromEarth(simulation, "Venus");
        assertFalse(window.outward());
        assertEquals(146, window.transferTime() / 86400, 15);
        // Venus trails Earth by about 54 degrees (306 degrees ahead)
        assertEquals(306, Math.toDegrees(window.requiredPhase()), 10);
        assertEquals(2_500, window.vInfinityOut(), 500);
    }

    @Test
    public void outerPlanetsTakeYearsTest() {
        Simulation simulation = Scenarios.solarSystem(60);
        assertEquals(2.7, fromEarth(simulation, "Jupiter").transferTime() / (365.25 * 86400), 0.3);
        assertEquals(30.6, fromEarth(simulation, "Neptune").transferTime() / (365.25 * 86400), 1.5);
    }

    @Test
    public void windowIsKeptUntilItPassesTest() {
        Simulation simulation = Scenarios.solarSystem(60);
        InterplanetaryTransfer.Window first = fromEarth(simulation, "Mars");
        assertSame(first, fromEarth(simulation, "Mars"));
        // another simulation has its own
        assertNotSame(first, fromEarth(Scenarios.solarSystem(60), "Mars"));
    }

    @Test
    public void onlyBetweenBodiesWithTheSameParentTest() {
        Simulation simulation = Scenarios.solarSystem(60);
        CelestialBody earth = simulation.getBody("Earth");
        assertTrue(InterplanetaryTransfer.handles(simulation, earth, simulation.getBody("Mars")));
        assertTrue(InterplanetaryTransfer.handles(simulation, simulation.getBody("Io"), simulation.getBody("Europa")));
        assertFalse(InterplanetaryTransfer.handles(simulation, earth, earth));
        assertFalse(InterplanetaryTransfer.handles(simulation, earth, simulation.getBody("Moon")));
        assertFalse(InterplanetaryTransfer.handles(simulation, simulation.getBody("Io"), simulation.getBody("Titan")));
        assertThrows(IllegalArgumentException.class,
                () -> InterplanetaryTransfer.findWindow(simulation, earth, simulation.getBody("Moon")));
        assertThrows(IllegalArgumentException.class, () -> InterplanetaryTransfer.findWindow(simulation, earth, null));
    }

    @Test
    public void predictClosestApproachTest() {
        Simulation simulation = Scenarios.solarSystem(60);
        Ephemeris ephemeris = Ephemeris.of(simulation, 400 * 86400);
        CelestialBody sun = simulation.getCentralBody();
        CelestialBody earth = simulation.getBody("Earth");
        // a ship riding along 5 million km behind Earth on its orbit never gets much closer
        Vector3D offset = earth.getPosition().subtract(sun.getPosition());
        Vector3D along = earth.getVelocity().subtract(sun.getVelocity()).normalize();
        Vector3D start = earth.getPosition().subtract(along.scale(5e9));
        InterplanetaryTransfer.Approach approach = InterplanetaryTransfer.predictClosestApproach(ephemeris, 3, start,
                earth.getVelocity(), 0, 30 * 86400);
        assertFalse(approach.hit());
        assertEquals(5e9, Math.abs(approach.signedDistance()), 1e9);

        // one heading straight at Earth from 1 million km hits it within a few days
        Vector3D toward = start.subtract(earth.getPosition()).normalize().scale(1e9);
        Vector3D near = earth.getPosition().add(toward);
        InterplanetaryTransfer.Approach hit = InterplanetaryTransfer.predictClosestApproach(ephemeris, 3, near,
                earth.getVelocity().subtract(toward.normalize().scale(5_000)), 0, 30 * 86400);
        assertTrue(hit.hit());
        assertTrue(Math.abs(hit.signedDistance()) < earth.getRadius() + 10_000);
        assertTrue(hit.time() > 86400 && hit.time() < 3 * 86400);
        assertTrue(offset.magnitude() > 1.4e11);
    }

    @Test
    public void ioToEuropaTest() {
        Simulation simulation = Scenarios.solarSystem(60);
        InterplanetaryTransfer.Window window = InterplanetaryTransfer.findWindow(simulation, simulation.getBody("Io"),
                simulation.getBody("Europa"));
        assertTrue(window.outward());
        // half an orbit with a = (421,800 + 671,100) / 2 km around Jupiter: about 1.3 days
        assertEquals(1.3, window.transferTime() / 86400, 0.15);
        // windows every 1 / (1/1.77 - 1/3.55) = 3.55 days
        assertEquals(3.55, window.synodicPeriod() / 86400, 0.2);
        assertTrue(window.departureTime() < 1.1 * window.synodicPeriod());
    }
}
