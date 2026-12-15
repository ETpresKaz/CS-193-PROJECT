import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * AutopilotTest
 * JUnit 5 tests for Autopilot. The missions are flown headless: one autopilot
 * decision, then one physics step, the same order the app uses.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */
public class AutopilotTest {

    private static void fly(Simulation simulation, Autopilot autopilot) {
        for (int i = 0; i < 3_000_000 && autopilot.isActive(); i++) {
            autopilot.beforeStep();
            simulation.setTimeStep(Math.min(1.0, autopilot.getMaxTimeStep()));
            simulation.update();
        }
    }

    @Test
    public void flyToMoonTest() {
        Simulation simulation = Scenarios.earthMoon(1.0);
        simulation.start();
        Autopilot autopilot = Autopilot.start(Autopilot.Mission.TO_MOON, simulation);
        fly(simulation, autopilot);

        CelestialBody moon = simulation.getCelestialBodies().get(1);
        assertEquals(Autopilot.Phase.DONE, autopilot.getPhase(), autopilot.getStatus());
        assertFalse(simulation.hasCrashed());
        assertSame(moon, simulation.getReferenceBody());
        OrbitalElements orbit = OrbitalElements.of(simulation.getShip(), moon);
        assertTrue(orbit.getEccentricity() < 0.01, "lunar orbit should be round, e = " + orbit.getEccentricity());
        assertEquals(Autopilot.LUNAR_ORBIT_ALTITUDE, orbit.getPeriapsis() - moon.getRadius(), 50_000);
        // about 3.1 km/s to leave Earth plus about 0.8 km/s to stop at the Moon
        assertEquals(3_900, simulation.getShip().getTotalDeltaV(), 200);
        assertEquals(BurnMode.NONE, simulation.getShip().getBurnMode());
        assertEquals(1.0, simulation.getShip().getThrottle());
        // the trip takes about 4.6 days plus the wait for the window
        assertTrue(simulation.getSimulationTime() > 4 * 86400 && simulation.getSimulationTime() < 6 * 86400);
    }

    @Test
    public void flyBackToEarthTest() {
        Simulation simulation = Scenarios.lunarOrbit(1.0);
        simulation.start();
        Autopilot autopilot = Autopilot.start(Autopilot.Mission.TO_EARTH, simulation);
        fly(simulation, autopilot);

        CelestialBody earth = simulation.getEarth();
        assertEquals(Autopilot.Phase.DONE, autopilot.getPhase(), autopilot.getStatus());
        assertFalse(simulation.hasCrashed());
        assertSame(earth, simulation.getReferenceBody());
        OrbitalElements orbit = OrbitalElements.of(simulation.getShip(), earth);
        assertTrue(orbit.getEccentricity() < 0.02, "Earth orbit should be nearly round, e = " + orbit.getEccentricity());
        assertEquals(Autopilot.EARTH_ORBIT_ALTITUDE, orbit.getPeriapsis() - earth.getRadius(), 150_000);
        assertTrue(autopilot.getCorrectionsDone() >= 1);
    }

    @Test
    public void cancelStopsEngineTest() {
        Simulation simulation = Scenarios.earthMoon(0.1);
        simulation.start();
        Autopilot autopilot = Autopilot.start(Autopilot.Mission.TO_MOON, simulation);
        // fly until the departure burn is running
        for (int i = 0; i < 1_000_000 && autopilot.getPhase() != Autopilot.Phase.DEPARTURE_BURN; i++) {
            autopilot.beforeStep();
            simulation.update();
        }
        assertEquals(BurnMode.PROGRADE, simulation.getShip().getBurnMode());
        assertEquals(Autopilot.BURN_TIME_STEP, autopilot.getMaxTimeStep());

        autopilot.cancel();
        assertEquals(Autopilot.Phase.CANCELLED, autopilot.getPhase());
        assertFalse(autopilot.isActive());
        assertEquals(BurnMode.NONE, simulation.getShip().getBurnMode());
        assertTrue(autopilot.getStatus().contains("cancelled"));
        // a cancelled autopilot does nothing
        simulation.getShip().setBurnMode(BurnMode.RADIAL_OUT);
        autopilot.beforeStep();
        assertEquals(BurnMode.RADIAL_OUT, simulation.getShip().getBurnMode());
    }

    @Test
    public void abortsOnCrashTest() {
        Simulation simulation = Scenarios.earthMoon(1.0);
        simulation.start();
        Autopilot autopilot = Autopilot.start(Autopilot.Mission.TO_MOON, simulation);
        Spacecraft ship = simulation.getShip();
        CelestialBody earth = simulation.getEarth();
        // drop the ship onto Earth
        ship.setPosition(earth.getPosition().add(new Vector2D(earth.getRadius() + 10, 0)));
        ship.setVelocity(earth.getVelocity().add(new Vector2D(-100, 0)));
        simulation.update();
        assertTrue(simulation.hasCrashed());
        autopilot.beforeStep();
        assertEquals(Autopilot.Phase.ABORTED, autopilot.getPhase());
        assertTrue(autopilot.getStatus().contains("crashed into Earth"));
    }

    @Test
    public void whyCannotStartTest() {
        assertEquals("No Moon in this scenario (try 4 or 5)",
                Autopilot.whyCannotStart(Autopilot.Mission.TO_MOON, Scenarios.lowOrbit(0.1)));
        assertEquals("Must be orbiting the Moon",
                Autopilot.whyCannotStart(Autopilot.Mission.TO_EARTH, Scenarios.earthMoon(0.1)));
        assertEquals("Must be orbiting Earth",
                Autopilot.whyCannotStart(Autopilot.Mission.TO_MOON, Scenarios.lunarOrbit(0.1)));
        assertNull(Autopilot.whyCannotStart(Autopilot.Mission.TO_MOON, Scenarios.earthMoon(0.1)));
        assertNull(Autopilot.whyCannotStart(Autopilot.Mission.TO_EARTH, Scenarios.lunarOrbit(0.1)));
        assertThrows(IllegalStateException.class,
                () -> Autopilot.start(Autopilot.Mission.TO_EARTH, Scenarios.earthMoon(0.1)));
        assertThrows(IllegalArgumentException.class, () -> Autopilot.whyCannotStart(null, Scenarios.earthMoon(0.1)));
    }

    @Test
    public void suggestedWarpTest() {
        Simulation simulation = Scenarios.earthMoon(0.1);
        simulation.start();
        Autopilot autopilot = Autopilot.start(Autopilot.Mission.TO_MOON, simulation);
        autopilot.beforeStep();
        // about 83 minutes to wait, spread over about 7 real seconds
        double warp = autopilot.getSuggestedWarp();
        assertTrue(warp > 500 && warp <= TimeWarp.MAX_WARP, "warp was " + warp);
        assertEquals(Double.POSITIVE_INFINITY, autopilot.getMaxTimeStep());
        autopilot.cancel();
        assertEquals(TimeWarp.MIN_WARP, autopilot.getSuggestedWarp());
    }

    @Test
    public void statusDescribesPhaseTest() {
        Simulation simulation = Scenarios.earthMoon(1.0);
        simulation.start();
        Autopilot autopilot = Autopilot.start(Autopilot.Mission.TO_MOON, simulation);
        assertEquals(Autopilot.Mission.TO_MOON, autopilot.getMission());
        autopilot.beforeStep();
        assertEquals(Autopilot.Phase.WAITING, autopilot.getPhase());
        assertTrue(autopilot.getStatus().startsWith("To Moon: waiting for launch window"));
    }
}
