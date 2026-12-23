import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class Vector3DTest {

    private static final double EPSILON = 1e-9;

// constructors and getters

    @Test
    public void testConstructorAndGetters() {
        Vector3D vector = new Vector3D(3.5, -7.2);
        assertEquals(3.5, vector.getX());
        assertEquals(-7.2, vector.getY());
    }

    @Test
    public void testZeroVector() {
        Vector3D vector = new Vector3D(0, 0);
        assertEquals(0.0, vector.getX());
        assertEquals(0.0, vector.getY());
        assertEquals(0.0, vector.magnitude());
        assertEquals(0.0, vector.magnitudeSquared());
    }

// magnitude and magnitudeSquared

    @Test
    public void testMagnitude() {
        Vector3D vector = new Vector3D(3, 4);
        assertEquals(5.0, vector.magnitude(), EPSILON);
    }

    @Test
    public void testMagnitudeNegativeComponents() {
        Vector3D vector = new Vector3D(-6, -8);
        assertEquals(10.0, vector.magnitude(), EPSILON);
    }

    @Test
    public void testMagnitudeSquared() {
        Vector3D vector = new Vector3D(3, 4);
        assertEquals(25.0, vector.magnitudeSquared(), EPSILON);
    }

// addition

    @Test
    public void testAddition() {
        Vector3D a = new Vector3D(3, 4);
        Vector3D b = new Vector3D(1, 2);
        Vector3D result = a.add(b);
        assertEquals(4.0, result.getX(), EPSILON);
        assertEquals(6.0, result.getY(), EPSILON);
    }

    @Test
    public void testAdditionWithNegativeValues() {
        Vector3D a = new Vector3D(5, -3);
        Vector3D b = new Vector3D(-2, 7);
        Vector3D result = a.add(b);
        assertEquals(3.0, result.getX(), EPSILON);
        assertEquals(4.0, result.getY(), EPSILON);
    }

    @Test
    public void testAdditionWithNull() {
        Vector3D vector = new Vector3D(1, 2);
        assertThrows(IllegalArgumentException.class, () -> {
            vector.add(null);
        });
    }

// subtraction

    @Test
    public void testSubtraction() {
        Vector3D a = new Vector3D(5, 8);
        Vector3D b = new Vector3D(2, 3);
        Vector3D result = a.subtract(b);
        assertEquals(3.0, result.getX(), EPSILON);
        assertEquals(5.0, result.getY(), EPSILON);
    }

    @Test
    public void testSubtractSelf() {
        Vector3D vector = new Vector3D(7, -4);
        Vector3D result = vector.subtract(vector);
        assertEquals(0.0, result.getX(), EPSILON);
        assertEquals(0.0, result.getY(), EPSILON);
    }

    @Test
    public void testSubtractionWithNull() {
        Vector3D vector = new Vector3D(1, 2);
        assertThrows(IllegalArgumentException.class, () -> {
            vector.subtract(null);
        });
    }

// scaling

    @Test
    public void testScale() {
        Vector3D vector = new Vector3D(3, 4);
        Vector3D result = vector.scale(2);
        assertEquals(6.0, result.getX(), EPSILON);
        assertEquals(8.0, result.getY(), EPSILON);
    }

    @Test
    public void testScaleNegative() {
        Vector3D vector = new Vector3D(3, -4);
        Vector3D result = vector.scale(-2);
        assertEquals(-6.0, result.getX(), EPSILON);
        assertEquals(8.0, result.getY(), EPSILON);
    }

    @Test
    public void testScaleZero() {
        Vector3D vector = new Vector3D(3, 4);
        Vector3D result = vector.scale(0);
        assertEquals(0.0, result.getX(), EPSILON);
        assertEquals(0.0, result.getY(), EPSILON);
    }

// normalization

    @Test
    public void testNormalize() {
        Vector3D vector = new Vector3D(3, 4);
        Vector3D result = vector.normalize();
        assertEquals(0.6, result.getX(), EPSILON);
        assertEquals(0.8, result.getY(), EPSILON);
        assertEquals(1.0, result.magnitude(), EPSILON);
    }

    @Test
    public void testNormalizeNegativeVector() {
        Vector3D vector = new Vector3D(-3, -4);
        Vector3D result = vector.normalize();
        assertEquals(-0.6, result.getX(), EPSILON);
        assertEquals(-0.8, result.getY(), EPSILON);
    }

    @Test
    public void testNormalizeZeroVector() {
        Vector3D vector = new Vector3D(0, 0);
        assertThrows(ArithmeticException.class, () -> {
            vector.normalize();
        });
    }

// dot product

    @Test
    public void testDotProduct() {
        Vector3D a = new Vector3D(3, 4);
        Vector3D b = new Vector3D(2, 5);
        assertEquals(26.0, a.dot(b), EPSILON);
    }

    @Test
    public void testDotProductPerpendicular() {
        Vector3D a = new Vector3D(1, 0);
        Vector3D b = new Vector3D(0, 1);
        assertEquals(0.0, a.dot(b), EPSILON);
    }

    @Test
    public void testDotProductNull() {
        Vector3D vector = new Vector3D(1, 2);
        assertThrows(IllegalArgumentException.class, () -> {
            vector.dot(null);
        });
    }

// cross product (z part, for vectors in the xy plane)

    @Test
    public void testCrossProduct() {
        Vector3D a = new Vector3D(3, 4);
        Vector3D b = new Vector3D(2, 5);
        assertEquals(7.0, a.crossZ(b), EPSILON);
    }

    @Test
    public void testCrossProductParallel() {
        Vector3D a = new Vector3D(2, 4);
        Vector3D b = new Vector3D(4, 8);
        assertEquals(0.0, a.crossZ(b), EPSILON);
    }

    @Test
    public void testCrossProductDirection() {
        Vector3D a = new Vector3D(1, 0);
        Vector3D b = new Vector3D(0, 1);
        assertEquals(1.0, a.crossZ(b), EPSILON);
        assertEquals(-1.0, b.crossZ(a), EPSILON);
    }

    @Test
    public void testCrossProductNull() {
        Vector3D vector = new Vector3D(1, 2);
        assertThrows(IllegalArgumentException.class, () -> {
            vector.crossZ(null);
        });
    }

// distance calculations

    @Test
    public void testDistanceTo() {
        Vector3D a = new Vector3D(0, 0);
        Vector3D b = new Vector3D(3, 4);
        assertEquals(5.0, a.distanceTo(b), EPSILON);
    }

    @Test
    public void testDistanceSymmetry() {
        Vector3D a = new Vector3D(10, -5);
        Vector3D b = new Vector3D(-3, 7);
        assertEquals(a.distanceTo(b), b.distanceTo(a), EPSILON);
    }

    @Test
    public void testDistanceToSelf() {
        Vector3D vector = new Vector3D(5, 9);
        assertEquals(0.0, vector.distanceTo(vector), EPSILON);
    }

    @Test
    public void testDistanceSquaredTo() {
        Vector3D a = new Vector3D(0, 0);
        Vector3D b = new Vector3D(3, 4);
        assertEquals(25.0, a.distanceSquaredTo(b), EPSILON);
    }

    @Test
    public void testDistanceToNull() {
        Vector3D vector = new Vector3D(1, 2);
        assertThrows(IllegalArgumentException.class, () -> {
            vector.distanceTo(null);
        });
    }

    @Test
    public void testDistanceSquaredToNull() {
        Vector3D vector = new Vector3D(1, 2);
        assertThrows(IllegalArgumentException.class, () -> {
            vector.distanceSquaredTo(null);
        });
    }

// negation

    @Test
    public void testNegate() {
        Vector3D vector = new Vector3D(3, -4);
        Vector3D result = vector.negate();
        assertEquals(-3.0, result.getX(), EPSILON);
        assertEquals(4.0, result.getY(), EPSILON);
    }

    @Test
    public void testDoubleNegation() {
        Vector3D vector = new Vector3D(3, -4);
        Vector3D result = vector.negate().negate();
        assertEquals(vector.getX(), result.getX(), EPSILON);
        assertEquals(vector.getY(), result.getY(), EPSILON);
    }

// angle

    @Test
    public void testAngle90Degrees() {
        Vector3D a = new Vector3D(1, 0);
        Vector3D b = new Vector3D(0, 1);
        assertEquals(Math.PI / 2, a.angle(b), EPSILON);
    }

    @Test
    public void testAngle180Degrees() {
        Vector3D a = new Vector3D(1, 0);
        Vector3D b = new Vector3D(-1, 0);
        assertEquals(Math.PI, a.angle(b), EPSILON);
    }

    @Test
    public void testAngleParallelVectors() {
        Vector3D a = new Vector3D(1, 1);
        Vector3D b = new Vector3D(2, 2);
        assertEquals(0.0, a.angle(b), EPSILON);
    }

    @Test
    public void testAngleWithZeroVector() {
        Vector3D a = new Vector3D(1, 0);
        Vector3D b = new Vector3D(0, 0);
        assertThrows(ArithmeticException.class, () -> {
            a.angle(b);
        });
    }

    @Test
    public void testAngleWithNull() {
        Vector3D vector = new Vector3D(1, 0);
        assertThrows(IllegalArgumentException.class, () -> {
            vector.angle(null);
        });
    }

 // rotation

    @Test
    public void testRotate90Degrees() {
        Vector3D vector = new Vector3D(1, 0);
        Vector3D result = vector.rotateAboutZ(Math.PI / 2);
        assertEquals(0.0, result.getX(), EPSILON);
        assertEquals(1.0, result.getY(), EPSILON);
    }

    @Test
    public void testRotate180Degrees() {
        Vector3D vector = new Vector3D(1, 0);
        Vector3D result = vector.rotateAboutZ(Math.PI);
        assertEquals(-1.0, result.getX(), EPSILON);
        assertEquals(0.0, result.getY(), EPSILON);
    }

    @Test
    public void testRotate360Degrees() {
        Vector3D vector = new Vector3D(3, 4);
        Vector3D result = vector.rotateAboutZ(2 * Math.PI);
        assertEquals(3.0, result.getX(), EPSILON);
        assertEquals(4.0, result.getY(), EPSILON);
    }

    @Test
    public void testRotationPreservesMagnitude() {
        Vector3D vector = new Vector3D(3, 4);
        Vector3D result = vector.rotateAboutZ(Math.PI / 3);
        assertEquals(vector.magnitude(), result.magnitude(), EPSILON);
    }

// immutability tests

    @Test
    public void testAdditionDoesNotModifyOriginal() {
        Vector3D a = new Vector3D(3, 4);
        Vector3D b = new Vector3D(1, 2);
        a.add(b);
        assertEquals(3.0, a.getX());
        assertEquals(4.0, a.getY());
    }

    @Test
    public void testScaleDoesNotModifyOriginal() {
        Vector3D vector = new Vector3D(3, 4);
        vector.scale(10);
        assertEquals(3.0, vector.getX());
        assertEquals(4.0, vector.getY());
    }

    @Test
    public void testRotateDoesNotModifyOriginal() {
        Vector3D vector = new Vector3D(3, 4);
        vector.rotateAboutZ(Math.PI / 2);
        assertEquals(3.0, vector.getX());
        assertEquals(4.0, vector.getY());
    }

// String representation

    @Test
    public void testToString() {
        Vector3D vector = new Vector3D(3, 4);
        assertEquals("Vector3D(3.0, 4.0, 0.0)", vector.toString());
    }

// 3D

    @Test
    public void testTwoArgumentConstructorIsInPlane() {
        assertEquals(0.0, new Vector3D(3, 4).getZ());
    }

    @Test
    public void testZComponentCarriesThroughArithmetic() {
        Vector3D a = new Vector3D(1, 2, 3);
        Vector3D b = new Vector3D(4, 5, 6);
        assertEquals(9.0, a.add(b).getZ(), EPSILON);
        assertEquals(-3.0, a.subtract(b).getZ(), EPSILON);
        assertEquals(6.0, a.scale(2).getZ(), EPSILON);
        assertEquals(-3.0, a.negate().getZ(), EPSILON);
        assertEquals(32.0, a.dot(b), EPSILON);
    }

    @Test
    public void testMagnitude3D() {
        Vector3D vector = new Vector3D(2, 3, 6);
        assertEquals(7.0, vector.magnitude(), EPSILON);
        assertEquals(49.0, vector.magnitudeSquared(), EPSILON);
        assertEquals(1.0, vector.normalize().magnitude(), EPSILON);
    }

    @Test
    public void testDistance3D() {
        Vector3D a = new Vector3D(1, 1, 1);
        Vector3D b = new Vector3D(3, 4, 7);
        assertEquals(7.0, a.distanceTo(b), EPSILON);
        assertEquals(49.0, a.distanceSquaredTo(b), EPSILON);
    }

    @Test
    public void testCrossUnitVectors() {
        assertVector(Vector3D.UNIT_Z, Vector3D.UNIT_X.cross(Vector3D.UNIT_Y));
        assertVector(Vector3D.UNIT_X, Vector3D.UNIT_Y.cross(Vector3D.UNIT_Z));
        assertVector(Vector3D.UNIT_Y, Vector3D.UNIT_Z.cross(Vector3D.UNIT_X));
        assertVector(Vector3D.UNIT_Z.negate(), Vector3D.UNIT_Y.cross(Vector3D.UNIT_X));
    }

    @Test
    public void testCrossIsPerpendicularToBoth() {
        Vector3D a = new Vector3D(1, -2, 3);
        Vector3D b = new Vector3D(4, 0, -1);
        Vector3D c = a.cross(b);
        assertEquals(0.0, c.dot(a), EPSILON);
        assertEquals(0.0, c.dot(b), EPSILON);
    }

    @Test
    public void testCrossZMatchesFullCrossInPlane() {
        Vector3D a = new Vector3D(3, 4);
        Vector3D b = new Vector3D(2, 5);
        Vector3D full = a.cross(b);
        assertEquals(full.getZ(), a.crossZ(b), EPSILON);
        assertEquals(0.0, full.getX(), EPSILON);
        assertEquals(0.0, full.getY(), EPSILON);
    }

    @Test
    public void testCrossNull() {
        assertThrows(IllegalArgumentException.class, () -> Vector3D.UNIT_X.cross(null));
    }

    @Test
    public void testAngleOutOfPlane() {
        assertEquals(Math.PI / 2, Vector3D.UNIT_X.angle(Vector3D.UNIT_Z), EPSILON);
        assertEquals(Math.PI / 4, Vector3D.UNIT_X.angle(new Vector3D(1, 0, 1)), EPSILON);
    }

    @Test
    public void testRotateAboutZKeepsZ() {
        Vector3D result = new Vector3D(1, 0, 5).rotateAboutZ(Math.PI / 2);
        assertVector(new Vector3D(0, 1, 5), result);
    }

    @Test
    public void testRotateAboutZAxisMatchesRotateAboutZ() {
        Vector3D vector = new Vector3D(3, 4, -2);
        assertVector(vector.rotateAboutZ(0.7), vector.rotateAbout(Vector3D.UNIT_Z, 0.7));
    }

    @Test
    public void testRotateAboutXAxis() {
        assertVector(Vector3D.UNIT_Z, Vector3D.UNIT_Y.rotateAbout(Vector3D.UNIT_X, Math.PI / 2));
    }

    @Test
    public void testRotateAboutAxisDoesNotNeedUnitAxis() {
        Vector3D result = Vector3D.UNIT_Y.rotateAbout(new Vector3D(10, 0, 0), Math.PI / 2);
        assertVector(Vector3D.UNIT_Z, result);
    }

    @Test
    public void testRotateAboutLeavesVectorOnAxisAlone() {
        Vector3D axis = new Vector3D(1, 2, 3);
        assertVector(axis, axis.rotateAbout(axis, 1.234));
    }

    @Test
    public void testRotateAboutPreservesMagnitude() {
        Vector3D vector = new Vector3D(3, -1, 2);
        Vector3D result = vector.rotateAbout(new Vector3D(1, 1, 0), 2.1);
        assertEquals(vector.magnitude(), result.magnitude(), EPSILON);
    }

    @Test
    public void testRotateAboutZeroAxis() {
        assertThrows(ArithmeticException.class, () -> Vector3D.UNIT_X.rotateAbout(Vector3D.ZERO, 1));
    }

    private static void assertVector(Vector3D expected, Vector3D actual) {
        assertEquals(expected.getX(), actual.getX(), EPSILON, "x of " + actual);
        assertEquals(expected.getY(), actual.getY(), EPSILON, "y of " + actual);
        assertEquals(expected.getZ(), actual.getZ(), EPSILON, "z of " + actual);
    }

    @Test
    public void testProjectOntoPlane() {
        Vector3D v = new Vector3D(3, 4, 5);
        assertVector(new Vector3D(3, 4, 0), v.projectOntoPlane(Vector3D.UNIT_Z));
        // the normal does not have to be unit length, and the result lies in the plane
        Vector3D normal = new Vector3D(1, 1, 1);
        assertEquals(0.0, v.projectOntoPlane(normal.scale(7)).dot(normal), EPSILON);
    }
}
