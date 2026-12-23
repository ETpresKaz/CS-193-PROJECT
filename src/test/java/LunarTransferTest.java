import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * LunarTransferTest
 * JUnit 5 tests for LunarTransfer
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */
public class LunarTransferTest {

    private static final double CAPTURE_ALTITUDE = 100_000;

    /**
     * Just Earth and a Moon on a circular 384,400 km orbit, a quarter turn ahead
     * of a ship in a 400 km orbit: the textbook setup the planner's numbers are
     * checked against. (The scenarios use the full solar system instead, where
     * the Sun bends the path; the autopilot tests fly that.)
     */
    private static Simulation textbookEarthMoon(double timeStep) {
        CelestialBody earth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector3D(0, 0), new Vector3D(0, 0),
                Constants.EARTH_RADIUS);
        CelestialBody moon = CelestialBody.inCircularOrbit("Moon", Constants.MOON_MASS, Constants.MOON_RADIUS, earth,
                Constants.MOON_ORBIT_RADIUS, Math.PI / 2);
        Spacecraft ship = Scenarios.shipInCircularOrbit("Ship", earth, 400_000, 0);
        return new Simulation(java.util.List.of(earth, moon), ship, timeStep);
    }

    private static CelestialBody moonOf(Simulation simulation) {
        return simulation.getBody("Moon");
    }

    private static LunarTransfer plan(Simulation simulation) {
        return LunarTransfer.plan(simulation.getShip(), simulation.getBody("Earth"), moonOf(simulation), CAPTURE_ALTITUDE);
    }

    @Test
    public void planNumbersTest() {
        LunarTransfer plan = plan(textbookEarthMoon(1.0));
        // the Moon starts a quarter orbit ahead of the ship
        assertEquals(90.0, Math.toDegrees(plan.getCurrentPhase()), 0.01);
        // pi - (moon rate x transfer time): the Moon must lead by about 116 degrees
        assertEquals(115.6, Math.toDegrees(plan.getRequiredPhase()), 0.1);
        assertEquals(3082.5, plan.getDepartureDeltaV(), 0.5);
        assertEquals(4.88, plan.getTransferTime() / 86400, 0.01);
        assertEquals(832, plan.getArrivalSpeed(), 1);
        assertEquals(5419, plan.getAimOffset() / 1000, 1);
        assertEquals(822, plan.getCaptureDeltaV(), 1);
        assertEquals(Constants.MOON_RADIUS + CAPTURE_ALTITUDE, plan.getCaptureRadius(), 1e-6);
        assertEquals(Constants.MOON_ORBIT_RADIUS - plan.getAimOffset(), plan.getTargetApoapsis(), 1.0);
    }

    @Test
    public void captureBurnFormulaTest() {
        LunarTransfer plan = plan(textbookEarthMoon(1.0));
        double moonMu = Constants.GRAVITATIONAL_CONSTANT * Constants.MOON_MASS;
        double rp = plan.getCaptureRadius();
        double vInf = plan.getArrivalSpeed();
        double expected = Math.sqrt(vInf * vInf + 2 * moonMu / rp) - Math.sqrt(moonMu / rp);
        assertEquals(expected, plan.getCaptureDeltaV(), 1e-9);
        double b = rp * Math.sqrt(1 + 2 * moonMu / (rp * vInf * vInf));
        assertEquals(b, plan.getAimOffset(), 1e-6);
    }

    @Test
    public void phaseMatchesAfterWaitingTest() {
        Simulation simulation = textbookEarthMoon(1.0);
        LunarTransfer before = plan(simulation);
        simulation.start();
        int steps = (int) Math.round(before.getTimeToWindow());
        for (int i = 0; i < steps; i++) {
            simulation.update();
        }
        LunarTransfer after = plan(simulation);
        assertEquals(Math.toDegrees(after.getRequiredPhase()), Math.toDegrees(after.getCurrentPhase()), 0.1);
    }

    @Test
    public void burnStartIsHalfABurnBeforeWindowTest() {
        LunarTransfer plan = plan(textbookEarthMoon(1.0));
        double halfBurn = Spacecraft.burnDuration(plan.getDepartureDeltaV()) / 2;
        assertEquals(154, halfBurn, 1);
        assertEquals(plan.getTimeToWindow() - halfBurn, plan.getTimeToBurnStart(), 1e-9);
    }

    @Test
    public void burnStartGoesNegativeDuringBurnTest() {
        // just after the window, the burn should still be "on", not jump to the next window
        Simulation simulation = textbookEarthMoon(1.0);
        LunarTransfer before = plan(simulation);
        simulation.start();
        int steps = (int) Math.round(before.getTimeToWindow()) + 30;
        for (int i = 0; i < steps; i++) {
            simulation.update();
        }
        LunarTransfer after = plan(simulation);
        assertTrue(after.getTimeToBurnStart() < 0, "burn should be in progress");
        assertTrue(after.getTimeToBurnStart() > -Spacecraft.burnDuration(after.getDepartureDeltaV()));
    }

    @Test
    public void synodicPeriodTest() {
        Simulation simulation = textbookEarthMoon(1.0);
        LunarTransfer plan = plan(simulation);
        Spacecraft ship = simulation.getShip();
        CelestialBody earth = simulation.getBody("Earth");
        Vector3D r = ship.getPosition().subtract(earth.getPosition());
        Vector3D v = ship.getVelocity().subtract(earth.getVelocity());
        Vector3D rm = moonOf(simulation).getPosition().subtract(earth.getPosition());
        Vector3D vm = moonOf(simulation).getVelocity().subtract(earth.getVelocity());
        double closing = r.crossZ(v) / r.magnitudeSquared() - rm.crossZ(vm) / rm.magnitudeSquared();
        assertEquals(2 * Math.PI / closing, plan.getSynodicPeriod(), 1e-6);
        assertTrue(plan.getTimeToWindow() < plan.getSynodicPeriod());
    }

    @Test
    public void mirroredSystemGivesSamePlanTest() {
        // flip y on everything: the ship and Moon now go clockwise, and the plan should not change
        Simulation normal = textbookEarthMoon(1.0);
        Simulation mirrored = textbookEarthMoon(1.0);
        for (Body body : mirrored.getAllBodies()) {
            body.setPosition(new Vector3D(body.getPosition().getX(), -body.getPosition().getY()));
            body.setVelocity(new Vector3D(body.getVelocity().getX(), -body.getVelocity().getY()));
        }
        LunarTransfer a = plan(normal);
        LunarTransfer b = plan(mirrored);
        assertEquals(a.getCurrentPhase(), b.getCurrentPhase(), 1e-9);
        assertEquals(a.getRequiredPhase(), b.getRequiredPhase(), 1e-9);
        assertEquals(a.getTimeToWindow(), b.getTimeToWindow(), 1e-6);
        assertEquals(a.getDepartureDeltaV(), b.getDepartureDeltaV(), 1e-9);
    }

    @Test
    public void instantBurnReachesMoonAndCapturesTest() {
        Simulation simulation = textbookEarthMoon(1.0);
        Spacecraft ship = simulation.getShip();
        CelestialBody earth = simulation.getBody("Earth");
        CelestialBody moon = moonOf(simulation);
        simulation.start();
        int wait = (int) Math.round(plan(simulation).getTimeToWindow());
        for (int i = 0; i < wait; i++) {
            simulation.update();
        }
        LunarTransfer plan = plan(simulation);
        Vector3D relative = ship.getVelocity().subtract(earth.getVelocity());
        ship.setVelocity(ship.getVelocity().add(relative.normalize().scale(plan.getDepartureDeltaV())));

        // coast until just past the closest point to the Moon, then circularize there
        double previous = Double.POSITIVE_INFINITY;
        boolean captured = false;
        for (int i = 0; i < (int) (plan.getTransferTime() * 1.2); i++) {
            simulation.update();
            assertFalse(simulation.hasCrashed());
            double distance = ship.getPosition().distanceTo(moon.getPosition());
            if (simulation.getReferenceBody() == moon && distance > previous) {
                double periapsisAltitude = previous - Constants.MOON_RADIUS;
                assertTrue(periapsisAltitude > 0 && periapsisAltitude < 2_000_000,
                        "closest approach should be near the planned 100 km, was " + periapsisAltitude);
                Vector3D moonRelative = ship.getVelocity().subtract(moon.getVelocity());
                double circular = Math.sqrt(Constants.GRAVITATIONAL_CONSTANT * Constants.MOON_MASS / previous);
                ship.setVelocity(moon.getVelocity().add(moonRelative.normalize().scale(circular)));
                // aiming inside the Moon's orbit should give a counterclockwise lunar orbit
                assertTrue(ship.getPosition().subtract(moon.getPosition()).crossZ(moonRelative) > 0);
                captured = true;
                break;
            }
            previous = distance;
        }
        assertTrue(captured, "ship should reach the Moon's sphere of influence");
        for (int i = 0; i < 86400; i++) {
            simulation.update();
        }
        assertFalse(simulation.hasCrashed());
        assertSame(moon, simulation.getReferenceBody());
        assertTrue(OrbitalElements.of(ship, moon).getEccentricity() < 0.05);
    }

    @Test
    public void finiteBurnToTargetApoapsisReachesMoonTest() {
        // fly it the way a player would: start at the burn time, burn prograde until apoapsis hits the target
        Simulation simulation = textbookEarthMoon(0.1);
        Spacecraft ship = simulation.getShip();
        CelestialBody earth = simulation.getBody("Earth");
        CelestialBody moon = moonOf(simulation);
        simulation.start();
        int wait = (int) Math.round(plan(simulation).getTimeToBurnStart() / 0.1);
        for (int i = 0; i < wait; i++) {
            simulation.update();
        }
        double targetApoapsis = plan(simulation).getTargetApoapsis();
        ship.setBurnMode(BurnMode.PROGRADE);
        while (OrbitalElements.of(ship, earth).getApoapsis() < targetApoapsis) {
            simulation.update();
        }
        ship.setBurnMode(BurnMode.NONE);
        assertEquals(3082.5, ship.getBurnDeltaV(), 20, "about the planned delta-v");

        simulation.setTimeStep(1.0);
        double closest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 6 * 86400 && !simulation.hasCrashed(); i++) {
            simulation.update();
            closest = Math.min(closest, ship.getPosition().distanceTo(moon.getPosition()) - Constants.MOON_RADIUS);
        }
        assertFalse(simulation.hasCrashed());
        assertTrue(closest < 2_000_000, "should pass close to the Moon, closest was " + closest);
    }

    @Test
    public void invalidArgumentsTest() {
        Simulation simulation = textbookEarthMoon(1.0);
        Spacecraft ship = simulation.getShip();
        CelestialBody earth = simulation.getBody("Earth");
        CelestialBody moon = moonOf(simulation);
        assertThrows(IllegalArgumentException.class, () -> LunarTransfer.plan(null, earth, moon, 0));
        assertThrows(IllegalArgumentException.class, () -> LunarTransfer.plan(ship, null, moon, 0));
        assertThrows(IllegalArgumentException.class, () -> LunarTransfer.plan(ship, earth, null, 0));
        assertThrows(IllegalArgumentException.class, () -> LunarTransfer.plan(ship, earth, moon, -1));
    }
}
