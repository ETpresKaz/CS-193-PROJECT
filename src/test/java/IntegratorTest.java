import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class IntegratorTest {

    private static final double G = Constants.GRAVITATIONAL_CONSTANT;
    private static final double EARTH_MASS = Constants.EARTH_MASS;
    private static final double ORBIT_RADIUS = 6_771_000.0; // ~400 km altitude (LEO)

    private final Integrator integrator = new Integrator();

    @Test
    public void nullBodyTest() {
        Body ship = createShip();
        assertThrows(IllegalArgumentException.class, () -> integrator.step(null, ship, 1.0));
    }

    @Test
    public void nullShipTest() {
        Body earth = createEarth();
        assertThrows(IllegalArgumentException.class, () -> integrator.step(earth, null, 1.0));
    }

    @Test
    public void zeroTimeStepTest() {
        Body earth = createEarth();
        Body ship = createShip();
        assertThrows(IllegalArgumentException.class, () -> integrator.step(earth, ship, 0.0));
    }

    @Test
    public void negativeTimeStepTest() {
        Body earth = createEarth();
        Body ship = createShip();
        assertThrows(IllegalArgumentException.class, () -> integrator.step(earth, ship, -1.0));
    }

    @Test
    public void positionUpdateTest() {
        Body earth = createEarth();
        Body ship = createShip();
        Vector3D oldPosition = ship.getPosition();
        Vector3D oldVelocity = ship.getVelocity();
        Vector3D acceleration = Gravity.calculateAcceleration(earth, ship);
        double dt = 1.0;
        Vector3D expectedPosition = oldPosition.add(oldVelocity.scale(dt)).add(acceleration.scale(0.5 * dt * dt));
        integrator.step(earth, ship, dt);
        assertEquals(expectedPosition.getX(),ship.getPosition().getX(), 1e-6);
        assertEquals(expectedPosition.getY(),ship.getPosition().getY(), 1e-6);
    }

    @Test
    public void velocityUpdateTest() {
        Body earth = createEarth();
        Body ship = createShip();
        Vector3D oldVelocity = ship.getVelocity();
        double dt = 1.0;
        Vector3D oldAcceleration = Gravity.calculateAcceleration(earth, ship);
        Vector3D expectedPosition = ship.getPosition().add(oldVelocity.scale(dt)).add(oldAcceleration.scale(0.5 * dt * dt));
        Body predictedShip = new Body("PredictedShip", ship.getMass(), expectedPosition, oldVelocity);
        Vector3D newAcceleration = Gravity.calculateAcceleration(earth, predictedShip);
        Vector3D expectedVelocity = oldVelocity.add(oldAcceleration.add(newAcceleration).scale(0.5 * dt));
        integrator.step(earth, ship, dt);
        assertEquals(expectedVelocity.getX(), ship.getVelocity().getX(), 1e-6);
        assertEquals(expectedVelocity.getY(), ship.getVelocity().getY(), 1e-6);
    }

    @Test
    public void accelerationUpdateTest() {
        Body earth = createEarth();
        Body ship = createShip();
        integrator.step(earth, ship, 1.0);
        // stored acceleration should match gravity at the ship's NEW position
        Vector3D expectedAcceleration = Gravity.calculateAcceleration(earth, ship);
        assertEquals(expectedAcceleration.getX(), ship.getAcceleration().getX(), 1e-9);
        assertEquals(expectedAcceleration.getY(), ship.getAcceleration().getY(), 1e-9);
    }

    @Test
    public void circularOrbitStabilityTest() {
        Body earth = createEarth();
        Body ship = createShip();
        double initialRadius = ORBIT_RADIUS;
        double dt = 1.0;
        // one full orbital period: T = 2*pi*sqrt(r^3 / GM)
        double period = 2 * Math.PI * Math.sqrt(Math.pow(ORBIT_RADIUS, 3) / (G * EARTH_MASS));
        int steps = (int) Math.round(period / dt);
        for (int i = 0; i < steps; i++) {
            integrator.step(earth, ship, dt);
        }
        double finalRadius = ship.getPosition().subtract(earth.getPosition()).magnitude();
        assertEquals(initialRadius, finalRadius, 1000.0);
    }

    @Test
    public void orbitalEnergyConservationTest() {
        Body earth = createEarth();
        Body ship = createShip();
        double initialEnergy = calculateSpecificEnergy(earth, ship);
        double dt = 1.0;
        for (int i = 0; i < 10_000; i++) {
            integrator.step(earth, ship, dt);
        }
        double finalEnergy = calculateSpecificEnergy(earth, ship);
        double relativeError = Math.abs((finalEnergy - initialEnergy) / initialEnergy);
        assertTrue(relativeError < 1e-5, "Orbital energy drifted too much: " + relativeError);
    }

    @Test
    public void sourceBodyUnchangedTest() {
        Body earth = createEarth();
        Body ship = createShip();
        integrator.step(earth, ship, 1.0);
        assertEquals(0.0, earth.getPosition().getX());
        assertEquals(0.0, earth.getPosition().getY());
        assertEquals(0.0, earth.getVelocity().getX());
        assertEquals(0.0, earth.getVelocity().getY());
    }

    @Test
    public void zeroThrustMatchesNoThrustTest() {
        Body earth = createEarth();
        Body shipA = createShip();
        Body shipB = createShip();
        integrator.step(earth, shipA, 1.0);
        integrator.step(earth, shipB, new Vector3D(0, 0), 1.0);
        assertEquals(shipA.getPosition().getX(), shipB.getPosition().getX());
        assertEquals(shipA.getPosition().getY(), shipB.getPosition().getY());
        assertEquals(shipA.getVelocity().getX(), shipB.getVelocity().getX());
        assertEquals(shipA.getVelocity().getY(), shipB.getVelocity().getY());
    }

    @Test
    public void thrustChangesVelocityTest() {
        // after one step, thrust should add exactly thrust * dt to the velocity
        Body earth = createEarth();
        Body coastingShip = createShip();
        Body burningShip = createShip();
        Vector3D thrust = new Vector3D(0, 10);
        integrator.step(earth, coastingShip, 1.0);
        integrator.step(earth, burningShip, thrust, 1.0);
        double extraSpeed = burningShip.getVelocity().getY() - coastingShip.getVelocity().getY();
        assertEquals(10.0, extraSpeed, 1e-3);
    }

    @Test
    public void nullThrustTest() {
        Body earth = createEarth();
        Body ship = createShip();
        assertThrows(IllegalArgumentException.class, () -> integrator.step(earth, ship, null, 1.0));
    }

// N-body step

    @Test
    public void nBodyNullListTest() {
        assertThrows(IllegalArgumentException.class, () -> integrator.stepAll(null, null, 1.0));
    }

    @Test
    public void nBodyBadTimeStepTest() {
        java.util.List<Body> bodies = java.util.List.of(createEarth(), createShip());
        assertThrows(IllegalArgumentException.class, () -> integrator.stepAll(bodies, null, 0.0));
    }

    @Test
    public void nBodyBothBodiesMoveTest() {
        // two equal masses at rest fall toward each other symmetrically
        Body a = new Body("A", 1e24, new Vector3D(-1e7, 0), new Vector3D(0, 0));
        Body b = new Body("B", 1e24, new Vector3D(1e7, 0), new Vector3D(0, 0));
        integrator.stepAll(java.util.List.of(a, b), null, 10.0);
        assertTrue(a.getPosition().getX() > -1e7);
        assertTrue(b.getPosition().getX() < 1e7);
        assertEquals(-a.getPosition().getX(), b.getPosition().getX(), 1e-6);
        assertEquals(-a.getVelocity().getX(), b.getVelocity().getX(), 1e-12);
    }

    @Test
    public void nBodyConservesMomentumTest() {
        Body a = new Body("A", 5e24, new Vector3D(0, 0), new Vector3D(0, -10));
        Body b = new Body("B", 1e23, new Vector3D(3e8, 0), new Vector3D(0, 1000));
        Body c = new Body("C", 1000, new Vector3D(7e6, 0), new Vector3D(0, 7500));
        java.util.List<Body> bodies = java.util.List.of(a, b, c);
        Vector3D before = momentum(bodies);
        for (int i = 0; i < 1000; i++) {
            integrator.stepAll(bodies, null, 10.0);
        }
        Vector3D after = momentum(bodies);
        assertEquals(before.getX(), after.getX(), 1e14);
        assertEquals(before.getY(), after.getY(), 1e14);
    }

    @Test
    public void nBodyMatchesTwoBodyForHeavyPlanetTest() {
        // with a 1000 kg ship, Earth barely moves, so N-body matches the fixed-Earth step
        Body earth = createEarth();
        Body ship = createShip();
        Body fixedEarth = createEarth();
        Body reference = createShip();
        for (int i = 0; i < 100; i++) {
            integrator.stepAll(java.util.List.of(earth, ship), null, 1.0);
            integrator.step(fixedEarth, reference, 1.0);
        }
        assertEquals(reference.getPosition().getX(), ship.getPosition().getX(), 1e-6);
        assertEquals(reference.getPosition().getY(), ship.getPosition().getY(), 1e-6);
    }

    @Test
    public void nBodyThrustOnlyAppliesToItsBodyTest() {
        Body a = new Body("A", 1000, new Vector3D(0, 0), new Vector3D(0, 0));
        Body b = new Body("B", 1000, new Vector3D(1e9, 0), new Vector3D(0, 0));
        integrator.stepAll(java.util.List.of(a, b), java.util.Map.of(a, new Vector3D(1, 0)), 1.0);
        assertEquals(0.5, a.getPosition().getX(), 1e-9);
        assertEquals(1e9, b.getPosition().getX(), 1e-9);
    }

    private Vector3D momentum(java.util.List<Body> bodies) {
        Vector3D total = new Vector3D(0, 0);
        for (Body body : bodies) {
            total = total.add(body.getVelocity().scale(body.getMass()));
        }
        return total;
    }

    private Body createEarth() {
        return new Body("Earth", EARTH_MASS, new Vector3D(0, 0), new Vector3D(0, 0));
    }

    private Body createShip() {
        double orbitalVelocity = Math.sqrt(G * EARTH_MASS / ORBIT_RADIUS);
        return new Body("Ship", 1000, new Vector3D(ORBIT_RADIUS, 0), new Vector3D(0, orbitalVelocity));
    }
    
    private double calculateSpecificEnergy(Body earth, Body ship) {
        double radius = ship.getPosition().subtract(earth.getPosition()).magnitude();
        double velocitySquared = ship.getVelocity().magnitudeSquared();
        return 0.5 * velocitySquared - (G * earth.getMass() / radius);
    }

    // ---------- 3D ----------

    /** A circular low Earth orbit tilted 45 degrees about the x axis. */
    private Body createTiltedShip() {
        double tilt = Math.toRadians(45);
        double orbitalVelocity = Math.sqrt(G * EARTH_MASS / ORBIT_RADIUS);
        return new Body("Ship", 1000, new Vector3D(ORBIT_RADIUS, 0),
                new Vector3D(0, orbitalVelocity).rotateAbout(Vector3D.UNIT_X, tilt));
    }

    @Test
    public void tiltedOrbitKeepsItsPlaneTest() {
        Body earth = createEarth();
        Body ship = createTiltedShip();
        Vector3D plane = ship.getPosition().cross(ship.getVelocity()).normalize();
        double period = 2 * Math.PI * Math.sqrt(Math.pow(ORBIT_RADIUS, 3) / (G * EARTH_MASS));
        double highest = 0;
        for (int i = 0; i < Math.round(period); i++) {
            integrator.step(earth, ship, 1.0);
            highest = Math.max(highest, ship.getPosition().getZ());
        }
        Vector3D after = ship.getPosition().cross(ship.getVelocity()).normalize();
        assertEquals(0.0, plane.angle(after), 1e-9, "the orbit plane should not turn");
        assertEquals(ORBIT_RADIUS, ship.getPosition().magnitude(), 1000.0);
        // a quarter of the way round it is as far above the equator as a 45 degree tilt allows
        assertEquals(ORBIT_RADIUS * Math.sin(Math.toRadians(45)), highest, 1000.0);
    }

    @Test
    public void stepSystemMovesShipsIn3DTest() {
        Body earth = createEarth();
        Body ship = createTiltedShip();
        Body reference = createTiltedShip();
        Body fixedEarth = createEarth();
        for (int i = 0; i < 600; i++) {
            integrator.stepSystem(java.util.List.of(earth), new double[] {6.371e6}, java.util.List.of(ship), null, 1.0);
            integrator.step(fixedEarth, reference, 1.0);
        }
        assertTrue(ship.getPosition().getZ() > 1e6, "the ship climbs out of the xy plane");
        assertEquals(0.0, ship.getPosition().distanceTo(reference.getPosition()), 1.0);
    }

    @Test
    public void nBodyConservesMomentumIn3DTest() {
        Body a = new Body("A", 5e24, new Vector3D(0, 0, 0), new Vector3D(0, -10, 3));
        Body b = new Body("B", 1e23, new Vector3D(3e8, 0, 5e7), new Vector3D(0, 1000, -200));
        Body c = new Body("C", 1e22, new Vector3D(-2e8, 1e8, -4e7), new Vector3D(300, -500, 800));
        java.util.List<Body> bodies = java.util.List.of(a, b, c);
        Vector3D before = momentum(bodies);
        for (int i = 0; i < 1000; i++) {
            integrator.stepAll(bodies, null, 60.0);
        }
        Vector3D after = momentum(bodies);
        assertTrue(Math.abs(c.getPosition().getZ() + 4e7) > 1e6, "C moved along z");
        assertEquals(0.0, after.subtract(before).magnitude(), 1e14);
    }
}
