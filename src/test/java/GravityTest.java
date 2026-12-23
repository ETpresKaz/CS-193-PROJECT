import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class GravityTest {

    private static final double EPSILON = 1e-9;

    private static final double EARTH_MASS = 5.972e24;
    private static final double EARTH_RADIUS = 6.371e6;
    private static final double SPACECRAFT_MASS = 1000.0;

    // Helper method for creating bodies
    private Body createBody(String name, double mass, double x, double y) {
        return new Body(
            name,
            mass,
            new Vector3D(x, y),
            new Vector3D(0, 0)
        );
    }

    // totalAcceleration sums every other body and skips the target itself
    @Test
    public void testTotalAccelerationSumsBodies() {
        Body a = createBody("A", EARTH_MASS, 0, 0);
        Body b = createBody("B", EARTH_MASS, 2 * EARTH_RADIUS, 0);
        Body target = createBody("Target", SPACECRAFT_MASS, EARTH_RADIUS, EARTH_RADIUS);
        Vector3D expected = Gravity.calculateAcceleration(a, target).add(Gravity.calculateAcceleration(b, target));
        Vector3D total = Gravity.totalAcceleration(target, java.util.List.of(a, b, target));
        assertEquals(expected.getX(), total.getX(), EPSILON);
        assertEquals(expected.getY(), total.getY(), EPSILON);
        // symmetric: sideways pulls cancel
        assertEquals(0.0, total.getX(), EPSILON);
    }

    @Test
    public void testTotalAccelerationOnlySelfIsZero() {
        Body target = createBody("Target", SPACECRAFT_MASS, 0, 0);
        Vector3D total = Gravity.totalAcceleration(target, java.util.List.of(target));
        assertEquals(0.0, total.magnitude(), 0.0);
    }

    @Test
    public void testTotalAccelerationNullArgs() {
        Body target = createBody("Target", SPACECRAFT_MASS, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> Gravity.totalAcceleration(null, java.util.List.of(target)));
        assertThrows(IllegalArgumentException.class, () -> Gravity.totalAcceleration(target, null));
    }

    // Test gravitational acceleration near Earth's surface
    @Test
    public void testEarthSurfaceGravity() {
        Body earth = createBody("Earth", EARTH_MASS, 0, 0);
        Body spacecraft = createBody("Spacecraft", SPACECRAFT_MASS, EARTH_RADIUS, 0);

        Vector3D acceleration = Gravity.calculateAcceleration(earth, spacecraft);

        double expected = Constants.GRAVITATIONAL_CONSTANT * EARTH_MASS / (EARTH_RADIUS * EARTH_RADIUS);

        assertEquals(-expected, acceleration.getX(), EPSILON);
        assertEquals(0.0, acceleration.getY(), EPSILON);
        assertEquals(9.82, acceleration.magnitude(), 0.02);
    }

    // Test gravity pointing in the positive X direction
    @Test
    public void testPositiveXDirection() {
        Body planet = createBody("Planet", EARTH_MASS, 1000, 0);
        Body spacecraft = createBody("Spacecraft", SPACECRAFT_MASS, 0, 0);

        Vector3D acceleration = Gravity.calculateAcceleration(planet, spacecraft);

        assertTrue(acceleration.getX() > 0);
        assertEquals(0.0, acceleration.getY(), EPSILON);
    }

    // Test gravity pointing in the negative X direction
    @Test
    public void testNegativeXDirection() {
        Body planet = createBody("Planet", EARTH_MASS, 0, 0);
        Body spacecraft = createBody("Spacecraft", SPACECRAFT_MASS, 1000, 0);

        Vector3D acceleration = Gravity.calculateAcceleration(planet, spacecraft);

        assertTrue(acceleration.getX() < 0);
        assertEquals(0.0, acceleration.getY(), EPSILON);
    }

    // Test gravity pointing in the positive Y direction
    @Test
    public void testPositiveYDirection() {
        Body planet = createBody("Planet", EARTH_MASS, 0, 1000);
        Body spacecraft = createBody("Spacecraft", SPACECRAFT_MASS, 0, 0);

        Vector3D acceleration = Gravity.calculateAcceleration(planet, spacecraft);

        assertEquals(0.0, acceleration.getX(), EPSILON);
        assertTrue(acceleration.getY() > 0);
    }

    // Test gravity pointing in the negative Y direction
    @Test
    public void testNegativeYDirection() {
        Body planet = createBody("Planet", EARTH_MASS, 0, 0);
        Body spacecraft = createBody("Spacecraft", SPACECRAFT_MASS, 0, 1000);

        Vector3D acceleration = Gravity.calculateAcceleration(planet, spacecraft);

        assertEquals(0.0, acceleration.getX(), EPSILON);
        assertTrue(acceleration.getY() < 0);
    }

    // Test gravity in both X and Y directions
    @Test
    public void testDiagonalGravity() {
        Body planet = createBody("Planet", EARTH_MASS, 0, 0);
        Body spacecraft = createBody("Spacecraft", SPACECRAFT_MASS, 1000, 1000);

        Vector3D acceleration = Gravity.calculateAcceleration(planet, spacecraft);

        assertTrue(acceleration.getX() < 0);
        assertTrue(acceleration.getY() < 0);

        // Equal displacement in X and Y should produce equal acceleration components
        assertEquals(acceleration.getX(), acceleration.getY(), EPSILON);
    }

    // Test inverse-square law: doubling distance quarters acceleration
    @Test
    public void testInverseSquareLaw() {
        Body planet = createBody("Planet", EARTH_MASS, 0, 0);

        Body spacecraft1 = createBody("Spacecraft1", SPACECRAFT_MASS, 1000, 0);
        Body spacecraft2 = createBody("Spacecraft2", SPACECRAFT_MASS, 2000, 0);

        Vector3D acceleration1 = Gravity.calculateAcceleration(planet, spacecraft1);
        Vector3D acceleration2 = Gravity.calculateAcceleration(planet, spacecraft2);

        assertEquals(
            acceleration1.magnitude() / 4.0,
            acceleration2.magnitude(),
            EPSILON
        );
    }

    // Test tripling distance reduces acceleration by factor of nine
    @Test
    public void testTripleDistance() {
        Body planet = createBody("Planet", EARTH_MASS, 0, 0);

        Body spacecraft1 = createBody("Spacecraft1", SPACECRAFT_MASS, 1000, 0);
        Body spacecraft2 = createBody("Spacecraft2", SPACECRAFT_MASS, 3000, 0);

        Vector3D acceleration1 = Gravity.calculateAcceleration(planet, spacecraft1);
        Vector3D acceleration2 = Gravity.calculateAcceleration(planet, spacecraft2);

        assertEquals(
            acceleration1.magnitude() / 9.0,
            acceleration2.magnitude(),
            EPSILON
        );
    }

    // Test doubling planet mass doubles gravitational acceleration
    @Test
    public void testDoublePlanetMass() {
        Body planet1 = createBody("Planet1", EARTH_MASS, 0, 0);
        Body planet2 = createBody("Planet2", EARTH_MASS * 2, 0, 0);

        Body spacecraft = createBody("Spacecraft", SPACECRAFT_MASS, 1000, 0);

        Vector3D acceleration1 = Gravity.calculateAcceleration(planet1, spacecraft);
        Vector3D acceleration2 = Gravity.calculateAcceleration(planet2, spacecraft);

        assertEquals(
            acceleration1.magnitude() * 2.0,
            acceleration2.magnitude(),
            EPSILON
        );
    }

    // Test spacecraft mass does not affect gravitational acceleration
    @Test
    public void testSpacecraftMassIndependence() {
        Body planet = createBody("Planet", EARTH_MASS, 0, 0);

        Body lightSpacecraft = createBody("Light", 100, 1000, 0);
        Body heavySpacecraft = createBody("Heavy", 100000, 1000, 0);

        Vector3D lightAcceleration = Gravity.calculateAcceleration(planet, lightSpacecraft);
        Vector3D heavyAcceleration = Gravity.calculateAcceleration(planet, heavySpacecraft);

        assertEquals(lightAcceleration.getX(), heavyAcceleration.getX(), EPSILON);
        assertEquals(lightAcceleration.getY(), heavyAcceleration.getY(), EPSILON);
    }

    // Test gravity works when planet is not at origin
    @Test
    public void testPlanetNotAtOrigin() {
        Body planet = createBody("Planet", EARTH_MASS, 5000, 5000);
        Body spacecraft = createBody("Spacecraft", SPACECRAFT_MASS, 6000, 5000);

        Vector3D acceleration = Gravity.calculateAcceleration(planet, spacecraft);

        assertTrue(acceleration.getX() < 0);
        assertEquals(0.0, acceleration.getY(), EPSILON);
    }

    // Test zero-mass source cannot be created (Body requires positive mass)
    @Test
    public void testZeroMassSource() {
        assertThrows(
            IllegalArgumentException.class,
            () -> createBody("Planet", 0, 0, 0)
        );
    }

    // Test null source throws exception
    @Test
    public void testNullSource() {
        Body spacecraft = createBody("Spacecraft", SPACECRAFT_MASS, 1000, 0);

        assertThrows(
            IllegalArgumentException.class,
            () -> Gravity.calculateAcceleration(null, spacecraft)
        );
    }

    // Test null target throws exception
    @Test
    public void testNullTarget() {
        Body planet = createBody("Planet", EARTH_MASS, 0, 0);

        assertThrows(
            IllegalArgumentException.class,
            () -> Gravity.calculateAcceleration(planet, null)
        );
    }

    // Test identical positions throw exception
    @Test
    public void testIdenticalPositions() {
        Body planet = createBody("Planet", EARTH_MASS, 1000, 1000);
        Body spacecraft = createBody("Spacecraft", SPACECRAFT_MASS, 1000, 1000);

        assertThrows(
            IllegalArgumentException.class,
            () -> Gravity.calculateAcceleration(planet, spacecraft)
        );
    }

    // Test calculating gravity does not modify body positions
    @Test
    public void testDoesNotModifyPositions() {
        Body planet = createBody("Planet", EARTH_MASS, 0, 0);
        Body spacecraft = createBody("Spacecraft", SPACECRAFT_MASS, 1000, 2000);

        Gravity.calculateAcceleration(planet, spacecraft);

        assertEquals(0.0, planet.getPosition().getX(), EPSILON);
        assertEquals(0.0, planet.getPosition().getY(), EPSILON);

        assertEquals(1000.0, spacecraft.getPosition().getX(), EPSILON);
        assertEquals(2000.0, spacecraft.getPosition().getY(), EPSILON);
    }

    // 3D: gravity pulls along z too
    @Test
    public void testAccelerationAlongZ() {
        Body earth = createBody("Earth", EARTH_MASS, 0, 0);
        Body ship = new Body("Ship", SPACECRAFT_MASS, new Vector3D(0, 0, EARTH_RADIUS), Vector3D.ZERO);
        Vector3D a = Gravity.calculateAcceleration(earth, ship);
        double g = Constants.GRAVITATIONAL_CONSTANT * EARTH_MASS / (EARTH_RADIUS * EARTH_RADIUS);
        assertEquals(0.0, a.getX(), EPSILON);
        assertEquals(0.0, a.getY(), EPSILON);
        assertEquals(-g, a.getZ(), EPSILON);
    }

    @Test
    public void testAccelerationUsesFull3DDistance() {
        Body earth = createBody("Earth", EARTH_MASS, 0, 0);
        Body ship = new Body("Ship", SPACECRAFT_MASS, new Vector3D(3e6, 4e6, 12e6), Vector3D.ZERO);
        Vector3D a = Gravity.calculateAcceleration(earth, ship);
        double d = 13e6;
        assertEquals(Constants.GRAVITATIONAL_CONSTANT * EARTH_MASS / (d * d), a.magnitude(), EPSILON);
        // points straight back at Earth
        assertEquals(Math.PI, a.angle(ship.getPosition()), 1e-12);
    }
}
