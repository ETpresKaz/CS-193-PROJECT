import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * TrajectoryPredictorTest
 * JUnit 5 tests for TrajectoryPredictor
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */
public class TrajectoryPredictorTest {

    @Test
    public void doesNotChangeRealSimulationTest() {
        Simulation simulation = Scenarios.earthMoon(1.0);
        Vector3D shipPosition = simulation.getShip().getPosition();
        Vector3D moonPosition = simulation.getBody("Moon").getPosition();
        TrajectoryPredictor.predict(simulation, 86400);
        assertSame(shipPosition, simulation.getShip().getPosition());
        assertSame(moonPosition, simulation.getBody("Moon").getPosition());
        assertEquals(0.0, simulation.getSimulationTime());
    }

    @Test
    public void circularOrbitPathStaysRoundTest() {
        Simulation simulation = Scenarios.lowOrbit(0.1);
        double r = simulation.getShip().getPosition().distanceTo(simulation.getBody("Earth").getPosition());
        double period = OrbitalElements.of(simulation.getShip(), simulation.getBody("Earth")).getPeriod();
        TrajectoryPredictor.Prediction prediction = TrajectoryPredictor.predict(simulation, period);
        assertSame(simulation.getBody("Earth"), prediction.getReferenceBody());
        assertTrue(prediction.getPath().size() > 100);
        for (Vector3D point : prediction.getPath()) {
            assertEquals(r, point.magnitude(), 0.001 * r);
        }
        assertNull(prediction.getCrashBody());
        assertEquals(400_000, prediction.getClosestApproach(simulation.getBody("Earth")), 1_000);
    }

    @Test
    public void predictsPeriapsisOfEllipseTest() {
        // start the elliptical orbit a quarter of the way round, so periapsis is still ahead
        Simulation simulation = Scenarios.ellipticalOrbit(1.0);
        OrbitalElements orbit = OrbitalElements.of(simulation.getShip(), simulation.getBody("Earth"));
        simulation.start();
        for (int i = 0; i < (int) (orbit.getPeriod() / 4); i++) {
            simulation.update();
        }
        TrajectoryPredictor.Prediction prediction = TrajectoryPredictor.predict(simulation, orbit.getPeriod());
        double periapsisAltitude = orbit.getPeriapsis() - Constants.EARTH_RADIUS;
        assertEquals(periapsisAltitude, prediction.getClosestApproach(simulation.getBody("Earth")), 5_000);
        double timeToPeriapsis = prediction.getClosestApproachTime(simulation.getBody("Earth"));
        assertTrue(timeToPeriapsis > orbit.getPeriod() / 2, "periapsis is more than half an orbit away");
    }

    @Test
    public void matchesRealSimulationTest() {
        // a coasting ship should go where the prediction said
        Simulation simulation = Scenarios.highOrbit(1.0);
        TrajectoryPredictor.Prediction prediction = TrajectoryPredictor.predict(simulation, 3600);
        Vector3D predictedEnd = prediction.getPath().get(prediction.getPath().size() - 1);
        simulation.start();
        double bestMatch = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 3600; i++) {
            simulation.update();
            Vector3D actual = simulation.getShip().getPosition().subtract(simulation.getBody("Earth").getPosition());
            bestMatch = Math.min(bestMatch, actual.distanceTo(predictedEnd));
        }
        // the predicted path's last point lies on the real path (within 1 km)
        assertTrue(bestMatch < 1_000, "prediction drifted " + bestMatch + " m");
    }

    @Test
    public void predictsCrashTest() {
        // stationary 1,000 km up: it falls straight down
        CelestialBody earth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector3D(0, 0), new Vector3D(0, 0), Constants.EARTH_RADIUS);
        Spacecraft ship = new Spacecraft("Ship", 1000, new Vector3D(Constants.EARTH_RADIUS + 1_000_000, 0), new Vector3D(0, 0));
        Simulation simulation = new Simulation(earth, ship, 1.0);
        TrajectoryPredictor.Prediction prediction = TrajectoryPredictor.predict(simulation, 3600);
        assertSame(earth, prediction.getCrashBody());
        assertTrue(prediction.getCrashTime() > 300 && prediction.getCrashTime() < 600,
                "free fall from 1,000 km takes about 7.5 minutes, got " + prediction.getCrashTime());
    }

    @Test
    public void stepSizeAdaptsTest() {
        CelestialBody earth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector3D(0, 0), new Vector3D(0, 0), Constants.EARTH_RADIUS);
        java.util.List<CelestialBody> bodies = java.util.List.of(earth);
        Body far = new Body("Far", 1000, new Vector3D(1e10, 0), new Vector3D(0, 100));
        Body close = new Body("Close", 1000, new Vector3D(Constants.EARTH_RADIUS + 1000, 0), new Vector3D(0, 1e6));
        Body leo = new Body("Leo", 1000, new Vector3D(6.771e6, 0), new Vector3D(0, 7670));
        assertEquals(TrajectoryPredictor.MAX_STEP, TrajectoryPredictor.stepSize(far, bodies));
        assertEquals(TrajectoryPredictor.MIN_STEP, TrajectoryPredictor.stepSize(close, bodies));
        assertEquals(TrajectoryPredictor.STEP_FRACTION * 6.771e6 / 7670, TrajectoryPredictor.stepSize(leo, bodies), 1e-9);
    }

    @Test
    public void signedClosestDistanceTest() {
        // counterclockwise orbit: positive; mirrored to clockwise: negative
        Simulation ccw = Scenarios.lowOrbit(0.1);
        TrajectoryPredictor.Prediction a = TrajectoryPredictor.predict(ccw, 600);
        double r = Constants.EARTH_RADIUS + 400_000;
        assertEquals(r, a.getSignedClosestDistance(ccw.getBody("Earth")), 1_000);
        Simulation cw = Scenarios.lowOrbit(0.1);
        Vector3D earthVelocity = cw.getBody("Earth").getVelocity();
        cw.getShip().setVelocity(earthVelocity.subtract(cw.getShip().getVelocity().subtract(earthVelocity)));
        TrajectoryPredictor.Prediction b = TrajectoryPredictor.predict(cw, 600);
        assertEquals(-r, b.getSignedClosestDistance(cw.getBody("Earth")), 1_000);
    }

    @Test
    public void predictWithBurnTest() {
        // a prograde burn raises the far side of the orbit, the real ship is untouched
        Simulation simulation = Scenarios.lowOrbit(1.0);
        Vector3D velocity = simulation.getShip().getVelocity();
        double period = OrbitalElements.of(simulation.getShip(), simulation.getBody("Earth")).getPeriod();
        TrajectoryPredictor.Prediction plain = TrajectoryPredictor.predict(simulation, period, 20_000, 0.0);
        TrajectoryPredictor.Prediction boosted = TrajectoryPredictor.predict(simulation, period, 20_000, 100.0);
        double plainMax = plain.getPath().stream().mapToDouble(Vector3D::magnitude).max().orElse(0);
        double boostedMax = boosted.getPath().stream().mapToDouble(Vector3D::magnitude).max().orElse(0);
        assertTrue(boostedMax > plainMax + 300_000, "100 m/s should raise apoapsis by several hundred km");
        assertSame(velocity, simulation.getShip().getVelocity());
    }

    @Test
    public void invalidArgumentsTest() {
        Simulation simulation = Scenarios.lowOrbit(0.1);
        assertThrows(IllegalArgumentException.class, () -> TrajectoryPredictor.predict(null, 10));
        assertThrows(IllegalArgumentException.class, () -> TrajectoryPredictor.predict(simulation, 0));
        assertThrows(IllegalArgumentException.class, () -> TrajectoryPredictor.predict(simulation, 10, 0));
        TrajectoryPredictor.Prediction prediction = TrajectoryPredictor.predict(simulation, 10);
        CelestialBody other = new CelestialBody("Other", 1, 1);
        assertThrows(IllegalArgumentException.class, () -> prediction.getClosestApproach(other));
    }
}
