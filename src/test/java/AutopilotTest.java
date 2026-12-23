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

        CelestialBody moon = simulation.getBody("Moon");
        assertEquals(Autopilot.Phase.DONE, autopilot.getPhase(), autopilot.getStatus());
        assertFalse(simulation.hasCrashed());
        assertSame(moon, simulation.getReferenceBody());
        OrbitalElements orbit = OrbitalElements.of(simulation.getShip(), moon);
        assertTrue(orbit.getEccentricity() < 0.01, "lunar orbit should be round, e = " + orbit.getEccentricity());
        assertEquals(TransferPlanner.captureAltitude(moon), orbit.getPeriapsis() - moon.getRadius(), 50_000);
        // about 3.1 km/s to leave Earth plus about 0.8 km/s to stop at the Moon
        assertEquals(3_900, simulation.getShip().getTotalDeltaV(), 200);
        assertEquals(BurnMode.NONE, simulation.getShip().getBurnMode());
        assertEquals(1.0, simulation.getShip().getThrottle());
        // the trip takes about 4.6 days plus the wait for the window
        assertTrue(simulation.getSimulationTime() > 4 * 86400 && simulation.getSimulationTime() < 6 * 86400);
        // the Moon's orbit is tilted 5 degrees from the ship's; the corrections bring the ship into the
        // Moon's plane, so it ends up orbiting the Moon in (close to) that plane
        Vector3D moonPlane = OrbitalElements.orbitNormal(moon, simulation.getBody("Earth"));
        assertTrue(orbit.getNormal().angle(moonPlane) < Math.toRadians(3),
                "lunar orbit should lie near the Moon's plane: " + Math.toDegrees(orbit.getNormal().angle(moonPlane)));
    }

    @Test
    public void flyBackToEarthTest() {
        Simulation simulation = Scenarios.lunarOrbit(1.0);
        simulation.start();
        Autopilot autopilot = Autopilot.start(Autopilot.Mission.TO_PLANET, simulation);
        fly(simulation, autopilot);

        CelestialBody earth = simulation.getBody("Earth");
        assertEquals(Autopilot.Phase.DONE, autopilot.getPhase(), autopilot.getStatus());
        assertFalse(simulation.hasCrashed());
        assertSame(earth, simulation.getReferenceBody());
        OrbitalElements orbit = OrbitalElements.of(simulation.getShip(), earth);
        assertTrue(orbit.getEccentricity() < 0.02, "Earth orbit should be nearly round, e = " + orbit.getEccentricity());
        assertEquals(TransferPlanner.captureAltitude(earth), orbit.getPeriapsis() - earth.getRadius(), 150_000);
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
        CelestialBody earth = simulation.getBody("Earth");
        // drop the ship onto Earth
        ship.setPosition(earth.getPosition().add(new Vector3D(earth.getRadius() + 10, 0)));
        ship.setVelocity(earth.getVelocity().add(new Vector3D(-100, 0)));
        simulation.update();
        assertTrue(simulation.hasCrashed());
        autopilot.beforeStep();
        assertEquals(Autopilot.Phase.ABORTED, autopilot.getPhase());
        assertTrue(autopilot.getStatus().contains("crashed into Earth"));
    }

    @Test
    public void whyCannotStartTest() {
        CelestialBody lonelyEarth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector3D(0, 0), new Vector3D(0, 0),
                Constants.EARTH_RADIUS);
        Simulation noMoon = new Simulation(lonelyEarth, Scenarios.shipInCircularOrbit("Ship", lonelyEarth, 400_000, 0), 0.1);
        assertEquals("No moon in this scenario (try 4, 5 or 6)",
                Autopilot.whyCannotStart(Autopilot.Mission.TO_MOON, noMoon));
        // planets are not moons: the autopilot never flies to the Sun
        Simulation solar = Scenarios.lowOrbit(0.1);
        assertEquals("The autopilot only flies between a planet and its moons, not Sun",
                Autopilot.whyCannotStart(Autopilot.Mission.TO_PLANET, solar, solar.getShip(), solar.getBody("Earth")));
        assertSame(solar.getBody("Moon"), Autopilot.defaultMoon(Autopilot.Mission.TO_MOON, solar, solar.getShip()));
        assertEquals("Must be orbiting Moon",
                Autopilot.whyCannotStart(Autopilot.Mission.TO_PLANET, Scenarios.earthMoon(0.1)));
        assertEquals("Must be orbiting Earth",
                Autopilot.whyCannotStart(Autopilot.Mission.TO_MOON, Scenarios.lunarOrbit(0.1)));
        assertNull(Autopilot.whyCannotStart(Autopilot.Mission.TO_MOON, Scenarios.earthMoon(0.1)));
        assertNull(Autopilot.whyCannotStart(Autopilot.Mission.TO_PLANET, Scenarios.lunarOrbit(0.1)));
        assertThrows(IllegalStateException.class,
                () -> Autopilot.start(Autopilot.Mission.TO_PLANET, Scenarios.earthMoon(0.1)));
        assertThrows(IllegalArgumentException.class, () -> Autopilot.whyCannotStart(null, Scenarios.earthMoon(0.1)));
    }

    @Test
    public void suggestedWarpTest() {
        Simulation simulation = Scenarios.earthMoon(0.1);
        simulation.start();
        Autopilot autopilot = Autopilot.start(Autopilot.Mission.TO_MOON, simulation);
        autopilot.beforeStep();
        // the wait for the launch window is spread over about 7 real seconds
        double warp = autopilot.getSuggestedWarp();
        assertTrue(warp > TimeWarp.MIN_WARP && warp <= TimeWarp.MAX_WARP, "warp was " + warp);
        // coasting steps are only held back so they don't overshoot the burn
        assertTrue(autopilot.getMaxTimeStep() > 100, "step was " + autopilot.getMaxTimeStep());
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

    // ---------- flying a plan from the T search (key G) ----------

    private static void assertCircularAt(Simulation simulation, double altitude, double tolerance) {
        CelestialBody earth = simulation.getBody("Earth");
        OrbitalElements orbit = OrbitalElements.of(simulation.getShip(), earth);
        assertTrue(orbit.getEccentricity() < 0.01, "orbit should be round, e = " + orbit.getEccentricity());
        assertEquals(altitude, orbit.getSemiMajorAxis() - earth.getRadius(), tolerance);
    }

    @Test
    public void flyAltitudeUpToGeostationaryTest() {
        Simulation simulation = Scenarios.lowOrbit(1.0);
        simulation.start();
        TransferPlanner.Plan plan = TransferPlanner.plan(simulation, simulation.getShip(), "35786 km");
        Autopilot autopilot = Autopilot.fly(plan, simulation, simulation.getShip());
        assertEquals(Autopilot.Mission.CHANGE_ALTITUDE, autopilot.getMission());
        fly(simulation, autopilot);
        assertEquals(Autopilot.Phase.DONE, autopilot.getPhase(), autopilot.getStatus());
        assertCircularAt(simulation, 35_786_000, 200_000);
        // about 2.4 km/s up plus 1.5 km/s to circularize
        assertEquals(plan.getTotalDeltaV(), simulation.getShip().getTotalDeltaV(), 100);
        assertEquals(BurnMode.NONE, simulation.getShip().getBurnMode());
        // a 5.3 hour coast, plus the burns
        assertTrue(simulation.getSimulationTime() < 7 * 3600);
    }

    @Test
    public void flyAltitudeDownTest() {
        Simulation simulation = Scenarios.highOrbit(1.0);
        simulation.start();
        TransferPlanner.Plan plan = TransferPlanner.plan(simulation, simulation.getShip(), "1000");
        Autopilot autopilot = Autopilot.fly(plan, simulation, simulation.getShip());
        fly(simulation, autopilot);
        assertEquals(Autopilot.Phase.DONE, autopilot.getPhase(), autopilot.getStatus());
        assertCircularAt(simulation, 1_000_000, 50_000);
        assertTrue(autopilot.getStatus().startsWith("Arrived"));
    }

    @Test
    public void flyMoonPlanTest() {
        Simulation simulation = Scenarios.earthMoon(1.0);
        simulation.start();
        TransferPlanner.Plan plan = TransferPlanner.plan(simulation, simulation.getShip(), "Moon");
        Autopilot autopilot = Autopilot.fly(plan, simulation, simulation.getShip());
        assertEquals(Autopilot.Mission.TO_MOON, autopilot.getMission());
        assertSame(simulation.getBody("Moon"), autopilot.getDestination());
        fly(simulation, autopilot);
        assertEquals(Autopilot.Phase.DONE, autopilot.getPhase(), autopilot.getStatus());
        assertSame(simulation.getBody("Moon"), simulation.getReferenceBody());
    }

    @Test
    public void whyCannotFlyTest() {
        Simulation fromEarth = Scenarios.lowOrbit(1.0);
        Spacecraft ship = fromEarth.getShip();
        assertNull(Autopilot.whyCannotFly(TransferPlanner.plan(fromEarth, ship, "500"), fromEarth, ship));
        assertNull(Autopilot.whyCannotFly(TransferPlanner.plan(fromEarth, ship, "Moon"), fromEarth, ship));
        TransferPlanner.Plan toMars = TransferPlanner.plan(fromEarth, ship, "Mars");
        assertNull(Autopilot.whyCannotFly(toMars, fromEarth, ship));
        // down to the Sun is not a moon trip
        assertTrue(Autopilot.whyCannotFly(TransferPlanner.plan(fromEarth, ship, "Sun"), fromEarth, ship)
                .startsWith("The autopilot only flies between a planet and its moons"));
        Simulation fromMoon = Scenarios.lunarOrbit(1.0);
        Spacecraft lunar = fromMoon.getShip();
        TransferPlanner.Plan home = TransferPlanner.plan(fromMoon, lunar, "Earth");
        assertNull(Autopilot.whyCannotFly(home, fromMoon, lunar));
        assertEquals(Autopilot.Mission.TO_PLANET, Autopilot.fly(home, fromMoon, lunar).getMission());
        Autopilot marsTrip = Autopilot.fly(toMars, fromEarth, ship);
        assertEquals(Autopilot.Mission.TO_SIBLING, marsTrip.getMission());
        assertSame(fromEarth.getBody("Mars"), marsTrip.getDestination());

        // moon to moon is flown too
        Simulation jupiter = Scenarios.solarSystem(1.0);
        Spacecraft atIo = Scenarios.shipInCircularOrbit("Io ship", jupiter.getBody("Io"), 200_000, 0);
        jupiter.addShip(atIo);
        TransferPlanner.Plan toEuropa = TransferPlanner.plan(jupiter, atIo, "Europa");
        assertNull(Autopilot.whyCannotFly(toEuropa, jupiter, atIo));
        assertEquals(Autopilot.Mission.TO_SIBLING, Autopilot.fly(toEuropa, jupiter, atIo).getMission());
        // but not to a moon too small to orbit
        Simulation mars = Scenarios.solarSystem(1.0);
        Spacecraft atDeimos = Scenarios.shipInCircularOrbit("Deimos ship", mars.getBody("Mars"), 1_000_000, 0);
        mars.addShip(atDeimos);
        assertEquals("Phobos is too small to orbit: its gravity only beats Mars's out to 7 km from its center",
                Autopilot.whyCannotFly(TransferPlanner.plan(mars, atDeimos, "Phobos"), mars, atDeimos));
        assertThrows(IllegalStateException.class,
                () -> Autopilot.fly(TransferPlanner.plan(mars, atDeimos, "Phobos"), mars, atDeimos));
        // a ship far out near the edge of Earth's pull has to come in closer first
        Simulation far = Scenarios.solarSystem(1.0);
        // Earth's sphere of influence reaches about 909,000 km; an orbit has to stay inside three quarters of it
        Spacecraft high = Scenarios.shipInCircularOrbit("High", far.getBody("Earth"), 750_000_000, 0);
        far.addShip(high);
        assertEquals("Must be in a closer orbit around Earth",
                Autopilot.whyCannotFly(TransferPlanner.plan(far, high, "Mars"), far, high));
        assertThrows(IllegalArgumentException.class,
                () -> Autopilot.start(Autopilot.Mission.CHANGE_ALTITUDE, fromEarth, ship, fromEarth.getBody("Moon")));
    }

    // ---------- between planets ----------

    /**
     * Flies S1 from low Earth orbit to a planet with the same steps the app takes at full warp.
     */
    private static Simulation flyFromEarthTo(String planet) {
        Simulation simulation = Scenarios.solarSystem(1.0);
        Spacecraft ship = Scenarios.launchShip(simulation, 1);
        simulation.start();
        TransferPlanner.Plan plan = TransferPlanner.plan(simulation, ship, planet);
        Autopilot autopilot = Autopilot.fly(plan, simulation, ship);
        assertEquals(Autopilot.Mission.TO_SIBLING, autopilot.getMission());
        for (int i = 0; i < 2_000_000 && autopilot.isActive(); i++) {
            autopilot.beforeStep();
            simulation.setTimeStep(Math.min(TimeWarp.MAX_TIME_STEP, autopilot.getMaxTimeStep()));
            simulation.update();
        }
        assertEquals(Autopilot.Phase.DONE, autopilot.getPhase(), autopilot.getStatus());
        assertEquals(3, autopilot.getCorrectionsDone());
        assertFalse(simulation.hasCrashed(ship));
        CelestialBody target = simulation.getBody(planet);
        assertSame(target, simulation.getReferenceBody(ship));
        OrbitalElements orbit = OrbitalElements.of(ship, target);
        assertTrue(orbit.getEccentricity() < 0.01, "orbit should be round, e = " + orbit.getEccentricity());
        assertTrue(orbit.getPeriapsis() > target.getRadius() + 50_000);
        assertEquals(BurnMode.NONE, ship.getBurnMode());
        return simulation;
    }

    @Test
    public void flyEarthToMarsTest() {
        Simulation simulation = flyFromEarthTo("Mars");
        Spacecraft ship = simulation.getShip();
        CelestialBody mars = simulation.getBody("Mars");
        OrbitalElements orbit = OrbitalElements.of(ship, mars);
        assertEquals(TransferPlanner.captureAltitude(mars), orbit.getSemiMajorAxis() - mars.getRadius(), 50_000);
        // about 3.4 km/s to leave Earth, 0.8 km/s halfway there to tilt into Mars's orbit plane
        // (Mars is 5.9 million km below Earth's when the ship arrives), 2.5 km/s to stop at Mars
        assertEquals(6_750, ship.getTotalDeltaV(), 300);
    }

    @Test
    public void flyEarthToVenusTest() {
        Simulation simulation = flyFromEarthTo("Venus");
        CelestialBody venus = simulation.getBody("Venus");
        OrbitalElements orbit = OrbitalElements.of(simulation.getShip(), venus);
        assertEquals(TransferPlanner.captureAltitude(venus), orbit.getSemiMajorAxis() - venus.getRadius(), 50_000);
    }

    @Test
    public void flyEarthToMercuryTest() {
        // the 8 km/s capture is far longer than the flyby, so it is rounded off with a second burn at apoapsis;
        // Mercury's orbit is tilted 7 degrees, and tilting into it halfway costs about 2 km/s more
        Simulation simulation = flyFromEarthTo("Mercury");
        assertTrue(simulation.getShip().getTotalDeltaV() < 17_000);
    }

    @Test
    public void flyEarthToJupiterTest() {
        flyFromEarthTo("Jupiter");
    }

    // ---------- between moons of one planet ----------

    private static Simulation flyBetweenMoons(String from, String to) {
        Simulation simulation = Scenarios.solarSystem(1.0);
        CelestialBody start = simulation.getBody(from);
        Spacecraft ship = Scenarios.shipInCircularOrbit("Moon hopper", start, TransferPlanner.captureAltitude(start), 0);
        simulation.addShip(ship);
        simulation.start();
        Autopilot autopilot = Autopilot.fly(TransferPlanner.plan(simulation, ship, to), simulation, ship);
        assertEquals(Autopilot.Mission.TO_SIBLING, autopilot.getMission());
        for (int i = 0; i < 2_000_000 && autopilot.isActive(); i++) {
            autopilot.beforeStep();
            simulation.setTimeStep(Math.min(TimeWarp.MAX_TIME_STEP, autopilot.getMaxTimeStep()));
            simulation.update();
        }
        assertEquals(Autopilot.Phase.DONE, autopilot.getPhase(), autopilot.getStatus());
        CelestialBody target = simulation.getBody(to);
        assertSame(target, simulation.getReferenceBody(ship));
        OrbitalElements orbit = OrbitalElements.of(ship, target);
        assertTrue(orbit.getEccentricity() < 0.01, "orbit should be round, e = " + orbit.getEccentricity());
        assertTrue(orbit.getPeriapsis() > target.getRadius() + 25_000);
        // the trips take a few days, after a wait for the window of at most a few days
        assertTrue(simulation.getSimulationTime() < 15 * 86400);
        return simulation;
    }

    @Test
    public void flyIoToEuropaTest() {
        Simulation simulation = flyBetweenMoons("Io", "Europa");
        // about 1.4 km/s to leave Io, 1.2 km/s to stop at Europa, plus a correction
        assertEquals(2_700, simulation.getShip().getTotalDeltaV(), 400);
    }

    @Test
    public void flyCallistoToIoTest() {
        // inward, from the outer big moon to the inner one
        flyBetweenMoons("Callisto", "Io");
    }

    @Test
    public void flyRheaToEnceladusTest() {
        // Enceladus's sphere of influence is under 500 km: the capture starts before the ship gets there
        Simulation simulation = flyBetweenMoons("Rhea", "Enceladus");
        // and the ship stays in orbit afterwards
        for (int i = 0; i < 2_000; i++) {
            simulation.setTimeStep(10);
            simulation.update();
        }
        assertSame(simulation.getBody("Enceladus"), simulation.getReferenceBody(simulation.getShip()));
        assertFalse(simulation.hasCrashed(simulation.getShip()));
    }
}
