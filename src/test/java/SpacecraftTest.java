import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * SpacecraftTest
 * JUnit 5 tests for Spacecraft thrust directions
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-11-27
 */
public class SpacecraftTest {

    private static final double THRUST = Spacecraft.THRUST_ACCELERATION;

    @Test
    public void defaultBurnModeIsNoneTest() {
        Spacecraft ship = createShip();
        assertEquals(BurnMode.NONE, ship.getBurnMode());
    }

    @Test
    public void noBurnGivesZeroThrustTest() {
        Spacecraft ship = createShip();
        Vector2D thrust = ship.getThrustAcceleration(createEarth());
        assertEquals(0.0, thrust.getX());
        assertEquals(0.0, thrust.getY());
    }

    @Test
    public void progradePointsAlongVelocityTest() {
        // ship is moving straight up (+y)
        Spacecraft ship = createShip();
        ship.setBurnMode(BurnMode.PROGRADE);
        Vector2D thrust = ship.getThrustAcceleration(createEarth());
        assertEquals(0.0, thrust.getX(), 1e-9);
        assertEquals(THRUST, thrust.getY(), 1e-9);
    }

    @Test
    public void retrogradePointsAgainstVelocityTest() {
        Spacecraft ship = createShip();
        ship.setBurnMode(BurnMode.RETROGRADE);
        Vector2D thrust = ship.getThrustAcceleration(createEarth());
        assertEquals(0.0, thrust.getX(), 1e-9);
        assertEquals(-THRUST, thrust.getY(), 1e-9);
    }

    @Test
    public void radialOutPointsAwayFromPlanetTest() {
        // ship is to the right of the planet (+x)
        Spacecraft ship = createShip();
        ship.setBurnMode(BurnMode.RADIAL_OUT);
        Vector2D thrust = ship.getThrustAcceleration(createEarth());
        assertEquals(THRUST, thrust.getX(), 1e-9);
        assertEquals(0.0, thrust.getY(), 1e-9);
    }

    @Test
    public void radialInPointsTowardPlanetTest() {
        Spacecraft ship = createShip();
        ship.setBurnMode(BurnMode.RADIAL_IN);
        Vector2D thrust = ship.getThrustAcceleration(createEarth());
        assertEquals(-THRUST, thrust.getX(), 1e-9);
        assertEquals(0.0, thrust.getY(), 1e-9);
    }

    @Test
    public void progradeWithZeroVelocityGivesZeroThrustTest() {
        Spacecraft ship = new Spacecraft("Ship", 1000, new Vector2D(7_000_000, 0), new Vector2D(0, 0));
        ship.setBurnMode(BurnMode.PROGRADE);
        Vector2D thrust = ship.getThrustAcceleration(createEarth());
        assertEquals(0.0, thrust.getX());
        assertEquals(0.0, thrust.getY());
    }

    @Test
    public void progradeIsRelativeToMovingPlanetTest() {
        // planet moving +x at 1000 m/s, ship moving +x at 1000 m/s and +y at 500 m/s:
        // relative to the planet the ship only moves +y, so prograde is straight up
        Body moon = new Body("Moon", 7e22, new Vector2D(0, 0), new Vector2D(1000, 0));
        Spacecraft ship = new Spacecraft("Ship", 1000, new Vector2D(2e6, 0), new Vector2D(1000, 500));
        ship.setBurnMode(BurnMode.PROGRADE);
        Vector2D thrust = ship.getThrustAcceleration(moon);
        assertEquals(0.0, thrust.getX(), 1e-9);
        assertEquals(THRUST, thrust.getY(), 1e-9);
    }

    @Test
    public void progradeMatchingPlanetVelocityGivesZeroThrustTest() {
        Body moon = new Body("Moon", 7e22, new Vector2D(0, 0), new Vector2D(1000, 0));
        Spacecraft ship = new Spacecraft("Ship", 1000, new Vector2D(2e6, 0), new Vector2D(1000, 0));
        ship.setBurnMode(BurnMode.PROGRADE);
        assertEquals(0.0, ship.getThrustAcceleration(moon).magnitude());
    }

    @Test
    public void nullBurnModeTest() {
        Spacecraft ship = createShip();
        assertThrows(IllegalArgumentException.class, () -> ship.setBurnMode(null));
    }

    @Test
    public void nullPlanetTest() {
        Spacecraft ship = createShip();
        assertThrows(IllegalArgumentException.class, () -> ship.getThrustAcceleration(null));
    }

    @Test
    public void progradeBurnSpeedsUpShipTest() {
        Body earth = createEarth();
        Spacecraft ship = createShip();
        double startSpeed = ship.getVelocity().magnitude();
        Integrator integrator = new Integrator();
        ship.setBurnMode(BurnMode.PROGRADE);
        for (int i = 0; i < 100; i++) {
            integrator.step(earth, ship, ship.getThrustAcceleration(earth), 0.1);
        }
        assertTrue(ship.getVelocity().magnitude() > startSpeed);
    }

    @Test
    public void retrogradeBurnSlowsDownShipTest() {
        Body earth = createEarth();
        Spacecraft ship = createShip();
        double startSpeed = ship.getVelocity().magnitude();
        Integrator integrator = new Integrator();
        ship.setBurnMode(BurnMode.RETROGRADE);
        for (int i = 0; i < 100; i++) {
            integrator.step(earth, ship, ship.getThrustAcceleration(earth), 0.1);
        }
        assertTrue(ship.getVelocity().magnitude() < startSpeed);
    }

    private Body createEarth() {
        return new Body("Earth", Constants.EARTH_MASS, new Vector2D(0, 0), new Vector2D(0, 0));
    }

// heading

    @Test
    public void initialHeadingAlongVelocityTest() {
        Spacecraft ship = createShip();
        assertEquals(0.0, ship.getHeading().getX(), 1e-12);
        assertEquals(1.0, ship.getHeading().getY(), 1e-12);
    }

    @Test
    public void initialHeadingWhenStationaryTest() {
        Spacecraft ship = new Spacecraft("Ship", 1000, new Vector2D(7e6, 0), new Vector2D(0, 0));
        assertEquals(1.0, ship.getHeading().magnitude(), 1e-12);
        assertEquals(1.0, new Spacecraft("Ship", 1000).getHeading().magnitude(), 1e-12);
    }

    @Test
    public void setHeadingNormalizesAndIgnoresZeroTest() {
        Spacecraft ship = createShip();
        ship.setHeading(new Vector2D(5, 0));
        assertEquals(1.0, ship.getHeading().getX(), 1e-12);
        ship.setHeading(new Vector2D(0, 0));
        assertEquals(1.0, ship.getHeading().getX(), 1e-12);
        assertThrows(IllegalArgumentException.class, () -> ship.setHeading(null));
    }

    @Test
    public void headingStaysFixedWhileCoastingTest() {
        // the bug: the ship used to turn to face its velocity as it went around Earth
        CelestialBody earth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector2D(0, 0), new Vector2D(0, 0),
                Constants.EARTH_RADIUS);
        Spacecraft ship = createShip();
        Vector2D start = ship.getHeading();
        Simulation simulation = new Simulation(earth, ship, 1.0);
        simulation.start();
        // about a quarter orbit: velocity has turned ~90 degrees
        for (int i = 0; i < 1400; i++) {
            simulation.update();
        }
        assertTrue(ship.getVelocity().normalize().dot(start) < 0.2, "velocity should have turned");
        assertEquals(start.getX(), ship.getHeading().getX(), 1e-12);
        assertEquals(start.getY(), ship.getHeading().getY(), 1e-12);
    }

    @Test
    public void burnTurnsShipThenItStaysTest() {
        CelestialBody earth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector2D(0, 0), new Vector2D(0, 0),
                Constants.EARTH_RADIUS);
        Spacecraft ship = createShip();
        Simulation simulation = new Simulation(earth, ship, 1.0);
        simulation.start();
        ship.setBurnMode(BurnMode.RADIAL_OUT);
        simulation.update();
        // ship was at +x when it burned radial out, so it points +x
        assertEquals(1.0, ship.getHeading().getX(), 1e-6);
        Vector2D afterBurn = ship.getHeading();
        ship.setBurnMode(BurnMode.NONE);
        for (int i = 0; i < 500; i++) {
            simulation.update();
        }
        assertSame(afterBurn, ship.getHeading());
    }

    @Test
    public void retrogradeBurnPointsShipBackwardTest() {
        CelestialBody earth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector2D(0, 0), new Vector2D(0, 0),
                Constants.EARTH_RADIUS);
        Spacecraft ship = createShip();
        Simulation simulation = new Simulation(earth, ship, 0.1);
        simulation.start();
        ship.setBurnMode(BurnMode.RETROGRADE);
        simulation.update();
        assertEquals(-1.0, ship.getHeading().getY(), 1e-3);
    }

// delta-v tracking

    @Test
    public void recordDeltaVAccumulatesTest() {
        Spacecraft ship = createShip();
        assertEquals(0.0, ship.getTotalDeltaV());
        ship.setBurnMode(BurnMode.PROGRADE);
        ship.recordDeltaV(10);
        ship.recordDeltaV(5);
        assertEquals(15.0, ship.getBurnDeltaV(), 1e-12);
        assertEquals(15.0, ship.getTotalDeltaV(), 1e-12);
        assertThrows(IllegalArgumentException.class, () -> ship.recordDeltaV(-1));
    }

    @Test
    public void newBurnResetsBurnCounterTest() {
        Spacecraft ship = createShip();
        ship.setBurnMode(BurnMode.PROGRADE);
        ship.recordDeltaV(10);
        // same mode again (the app sets it every frame): keeps counting
        ship.setBurnMode(BurnMode.PROGRADE);
        assertEquals(10.0, ship.getBurnDeltaV(), 1e-12);
        // engine off: last burn stays readable
        ship.setBurnMode(BurnMode.NONE);
        assertEquals(10.0, ship.getBurnDeltaV(), 1e-12);
        // a new burn starts from zero, the total keeps going
        ship.setBurnMode(BurnMode.RETROGRADE);
        ship.recordDeltaV(3);
        assertEquals(3.0, ship.getBurnDeltaV(), 1e-12);
        assertEquals(13.0, ship.getTotalDeltaV(), 1e-12);
    }

    @Test
    public void simulationRecordsThrustDeltaVTest() {
        CelestialBody earth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector2D(0, 0), new Vector2D(0, 0),
                Constants.EARTH_RADIUS);
        Spacecraft ship = createShip();
        Simulation simulation = new Simulation(earth, ship, 0.1);
        simulation.start();
        ship.setBurnMode(BurnMode.PROGRADE);
        for (int i = 0; i < 100; i++) {
            simulation.update();
        }
        // 10 s of 10 m/s^2
        assertEquals(100.0, ship.getBurnDeltaV(), 1e-9);
        ship.setBurnMode(BurnMode.NONE);
        simulation.update();
        assertEquals(100.0, ship.getTotalDeltaV(), 1e-9);
    }

    @Test
    public void throttleScalesThrustTest() {
        Spacecraft ship = createShip();
        ship.setBurnMode(BurnMode.PROGRADE);
        ship.setThrottle(0.25);
        assertEquals(0.25 * THRUST, ship.getThrustAcceleration(createEarth()).magnitude(), 1e-9);
        ship.setThrottle(0);
        assertEquals(0.0, ship.getThrustAcceleration(createEarth()).magnitude(), 1e-12);
        assertThrows(IllegalArgumentException.class, () -> ship.setThrottle(1.5));
        assertThrows(IllegalArgumentException.class, () -> ship.setThrottle(-0.1));
        assertThrows(IllegalArgumentException.class, () -> ship.setThrottle(Double.NaN));
    }

    @Test
    public void throttledBurnRecordsLessDeltaVTest() {
        CelestialBody earth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector2D(0, 0), new Vector2D(0, 0),
                Constants.EARTH_RADIUS);
        Spacecraft ship = createShip();
        Simulation simulation = new Simulation(earth, ship, 0.1);
        simulation.start();
        ship.setBurnMode(BurnMode.PROGRADE);
        ship.setThrottle(0.3);
        simulation.update();
        // 30% of 10 m/s^2 for 0.1 s
        assertEquals(0.3, ship.getBurnDeltaV(), 1e-12);
    }

    @Test
    public void burnDurationTest() {
        assertEquals(308.25, Spacecraft.burnDuration(3082.5), 1e-9);
        assertEquals(10.0, Spacecraft.burnDuration(-100), 1e-9);
    }

    private Spacecraft createShip() {
        double radius = 6_771_000.0;
        double speed = Math.sqrt(Constants.GRAVITATIONAL_CONSTANT * Constants.EARTH_MASS / radius);
        return new Spacecraft("Ship", 1000, new Vector2D(radius, 0), new Vector2D(0, speed));
    }
}
