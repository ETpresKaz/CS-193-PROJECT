import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static org.junit.jupiter.api.Assertions.*;

/**
 * BackgroundSearchTest
 * Course correction searches running on another thread, the way the app runs
 * them: the trip must come out exactly the same as with the search run
 * straight away, and simulation time must hold still while a search runs.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */
public class BackgroundSearchTest {
    private ExecutorService searches;

    @BeforeEach
    public void setUp() {
        searches = Executors.newSingleThreadExecutor();
    }

    @AfterEach
    public void tearDown() {
        searches.shutdownNow();
    }

    /**
     * Flies like the app: one autopilot decision, then one step, but no step while a search runs.
     * @return how many times the autopilot was found thinking
     */
    private static int fly(Simulation simulation, Autopilot autopilot, double maxStep) throws InterruptedException {
        int thinking = 0;
        for (int i = 0; i < 3_000_000 && autopilot.isActive(); i++) {
            autopilot.beforeStep();
            if (autopilot.isThinking()) {
                thinking++;
                double heldAt = simulation.getSimulationTime();
                Thread.sleep(1);
                assertEquals(heldAt, simulation.getSimulationTime());
                continue;
            }
            simulation.setTimeStep(Math.min(maxStep, autopilot.getMaxTimeStep()));
            simulation.update();
        }
        return thinking;
    }

    private void assertSameTrip(Simulation inline, Simulation background) {
        Spacecraft a = inline.getShip();
        Spacecraft b = background.getShip();
        assertEquals(inline.getSimulationTime(), background.getSimulationTime());
        assertEquals(a.getTotalDeltaV(), b.getTotalDeltaV());
        assertEquals(a.getPosition().getX(), b.getPosition().getX());
        assertEquals(a.getPosition().getY(), b.getPosition().getY());
    }

    @Test
    public void moonTripInTheBackgroundTest() throws InterruptedException {
        Simulation inline = Scenarios.earthMoon(1.0);
        inline.start();
        Autopilot first = Autopilot.start(Autopilot.Mission.TO_MOON, inline);
        assertEquals(0, fly(inline, first, 1.0));

        Simulation background = Scenarios.earthMoon(1.0);
        background.start();
        Autopilot second = Autopilot.start(Autopilot.Mission.TO_MOON, background);
        second.searchInBackground(searches);
        assertTrue(fly(background, second, 1.0) > 0, "the searches should have run in the background");

        assertEquals(Autopilot.Phase.DONE, second.getPhase(), second.getStatus());
        assertEquals(2, second.getCorrectionsDone());
        assertSameTrip(inline, background);
        assertEquals(first.getMathLog(), second.getMathLog());
    }

    @Test
    public void moonToMoonTripInTheBackgroundTest() throws InterruptedException {
        Simulation[] runs = new Simulation[2];
        for (int run = 0; run < 2; run++) {
            Simulation simulation = Scenarios.solarSystem(1.0);
            CelestialBody io = simulation.getBody("Io");
            Spacecraft ship = Scenarios.shipInCircularOrbit("Hopper", io, TransferPlanner.captureAltitude(io), 0);
            simulation.addShip(ship);
            simulation.start();
            Autopilot autopilot = Autopilot.fly(TransferPlanner.plan(simulation, ship, "Europa"), simulation, ship);
            if (run == 1) {
                autopilot.searchInBackground(searches);
            }
            fly(simulation, autopilot, TimeWarp.MAX_TIME_STEP);
            assertEquals(Autopilot.Phase.DONE, autopilot.getPhase(), autopilot.getStatus());
            assertEquals(3, autopilot.getCorrectionsDone());
            runs[run] = simulation;
        }
        assertSameTrip(runs[0], runs[1]);
    }

    @Test
    public void statusWhileThinkingTest() throws InterruptedException {
        Simulation simulation = Scenarios.earthMoon(1.0);
        simulation.start();
        Autopilot autopilot = Autopilot.start(Autopilot.Mission.TO_MOON, simulation);
        autopilot.searchInBackground(searches);
        for (int i = 0; i < 3_000_000 && !autopilot.isThinking(); i++) {
            autopilot.beforeStep();
            if (!autopilot.isThinking()) {
                simulation.setTimeStep(Math.min(1.0, autopilot.getMaxTimeStep()));
                simulation.update();
            }
        }
        assertTrue(autopilot.isThinking());
        assertEquals("To Moon: working out course correction 1", autopilot.getStatus());
        // the real ship is left alone while the search works on its copy
        Vector2D before = simulation.getShip().getPosition();
        autopilot.frame(10);
        assertEquals(TimeWarp.MIN_WARP, autopilot.getSuggestedWarp());
        Thread.sleep(50);
        assertEquals(before.getX(), simulation.getShip().getPosition().getX());
        assertEquals(before.getY(), simulation.getShip().getPosition().getY());

        // cancelling drops the search
        autopilot.cancel();
        assertFalse(autopilot.isThinking());
        assertFalse(autopilot.isActive());
        assertEquals(BurnMode.NONE, simulation.getShip().getBurnMode());
    }

    @Test
    public void snapshotTest() {
        Simulation simulation = Scenarios.solarSystem(1.0);
        Spacecraft ship = Scenarios.launchShip(simulation, 1);
        Scenarios.launchShip(simulation, 2);
        simulation.start();
        for (int i = 0; i < 100; i++) {
            simulation.update();
        }
        Simulation copy = simulation.snapshot(ship);
        assertEquals(simulation.getSimulationTime(), copy.getSimulationTime());
        assertEquals(1, copy.getShips().size());
        Spacecraft shipCopy = copy.getShip();
        assertNotSame(ship, shipCopy);
        assertEquals(ship.getName(), shipCopy.getName());
        assertEquals(ship.getPosition().getX(), shipCopy.getPosition().getX());
        assertEquals("Earth", copy.getReferenceBody(shipCopy).getName());
        assertEquals(simulation.getCelestialBodies().size(), copy.getCelestialBodies().size());
        for (int i = 0; i < copy.getCelestialBodies().size(); i++) {
            CelestialBody original = simulation.getCelestialBodies().get(i);
            CelestialBody body = copy.getCelestialBodies().get(i);
            assertNotSame(original, body);
            assertEquals(original.getName(), body.getName());
            assertEquals(original.getPosition().getY(), body.getPosition().getY());
            CelestialBody parent = simulation.getParent(original);
            assertEquals(parent == null ? null : parent.getName(),
                    copy.getParent(body) == null ? null : copy.getParent(body).getName());
        }
        assertSame(copy.getBody("Earth"), copy.getParent(copy.getBody("Moon")));

        // running the copy leaves the real one alone
        Vector2D earth = simulation.getBody("Earth").getPosition();
        copy.start();
        copy.update();
        assertEquals(earth.getX(), simulation.getBody("Earth").getPosition().getX());
        assertEquals(ship.getPosition().getX(), simulation.getShip(ship.getName()).getPosition().getX());
        assertNotEquals(earth.getX(), copy.getBody("Earth").getPosition().getX());
        assertThrows(IllegalArgumentException.class,
                () -> simulation.snapshot(new Spacecraft("Stranger", 1000, new Vector2D(0, 0), new Vector2D(0, 0))));
    }
}
