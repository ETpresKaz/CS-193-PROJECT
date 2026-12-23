/**
 * Vector3D class
 * Immutable 3D vector x, y, z for position, velocity, acceleration.
 *
 * The simulation still runs in the xy plane (z = 0), so the two argument
 * constructor builds a vector in that plane. The methods whose names end in
 * "Z" (crossZ, rotateAboutZ) are the places that still assume a flat world:
 * search for them when the orbits get tilted.
 *
 * @author Ethan Kazenske
 * @version 2.0
 * @since 2026-11-05
 */

public class Vector3D {
    public static final Vector3D ZERO = new Vector3D(0, 0, 0);
    public static final Vector3D UNIT_X = new Vector3D(1, 0, 0);
    public static final Vector3D UNIT_Y = new Vector3D(0, 1, 0);
    public static final Vector3D UNIT_Z = new Vector3D(0, 0, 1);

    private final double x;
    private final double y;
    private final double z;

    public Vector3D(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** A vector in the xy plane (z = 0). */
    public Vector3D(double x, double y) {
        this(x, y, 0);
    }

    public double getX() {
        return this.x;
    }

    public double getY() {
        return this.y;
    }

    public double getZ() {
        return this.z;
    }

    public double magnitude() {
        return Math.sqrt(magnitudeSquared());
    }

    public double magnitudeSquared() {
        return x * x + y * y + z * z;
    }

    public Vector3D add(Vector3D other) {
        requireNonNull(other);
        return new Vector3D(this.x + other.x, this.y + other.y, this.z + other.z);
    }

    public Vector3D subtract(Vector3D other) {
        requireNonNull(other);
        return new Vector3D(this.x - other.x, this.y - other.y, this.z - other.z);
    }

    public Vector3D scale(double scalar) {
        return new Vector3D(this.x * scalar, this.y * scalar, this.z * scalar);
    }

    public Vector3D normalize() {
        double mag = this.magnitude();
        if (mag == 0) {
            throw new ArithmeticException("Cannot normalize a zero vector");
        }
        return new Vector3D(this.x / mag, this.y / mag, this.z / mag);
    }

    public double dot(Vector3D other) {
        requireNonNull(other);
        return this.x * other.x + this.y * other.y + this.z * other.z;
    }

    /** The full cross product this × other. */
    public Vector3D cross(Vector3D other) {
        requireNonNull(other);
        return new Vector3D(
                this.y * other.z - this.z * other.y,
                this.z * other.x - this.x * other.z,
                this.x * other.y - this.y * other.x);
    }

    /**
     * The z part of this × other: xᵃyᵇ − yᵃxᵇ. For two vectors in the xy plane
     * this is the whole cross product, and its sign says which way one turns
     * into the other (positive is counterclockwise seen from +z).
     */
    public double crossZ(Vector3D other) {
        requireNonNull(other);
        return this.x * other.y - this.y * other.x;
    }

    public double distanceTo(Vector3D other) {
        return Math.sqrt(distanceSquaredTo(other));
    }

    public double distanceSquaredTo(Vector3D other) {
        requireNonNull(other);
        double dx = this.x - other.x;
        double dy = this.y - other.y;
        double dz = this.z - other.z;
        return dx * dx + dy * dy + dz * dz;
    }

    public Vector3D negate() {
        return new Vector3D(-this.x, -this.y, -this.z);
    }

    /**
     * The part of this vector that lies in the plane with the given normal:
     * v − n (n · v), with n the normal made unit length.
     */
    public Vector3D projectOntoPlane(Vector3D normal) {
        requireNonNull(normal);
        Vector3D n = normal.normalize();
        return this.subtract(n.scale(n.dot(this)));
    }

    /** The angle between the two vectors, from 0 to π. */
    public double angle(Vector3D other) {
        requireNonNull(other);
        if (this.magnitudeSquared() == 0 || other.magnitudeSquared() == 0) {
            throw new ArithmeticException("Cannot calculate angle with a zero vector");
        }
        return Math.atan2(this.cross(other).magnitude(), this.dot(other));
    }

    /** Rotates the vector about the z axis, counterclockwise seen from +z. */
    public Vector3D rotateAboutZ(double angle) {
        double cosTheta = Math.cos(angle);
        double sinTheta = Math.sin(angle);
        return new Vector3D(
                this.x * cosTheta - this.y * sinTheta,
                this.x * sinTheta + this.y * cosTheta,
                this.z);
    }

    /**
     * Rotates the vector about any axis by the right-hand rule (Rodrigues'
     * rotation formula): v cosθ + (k × v) sinθ + k (k · v)(1 − cosθ).
     */
    public Vector3D rotateAbout(Vector3D axis, double angle) {
        requireNonNull(axis);
        Vector3D k = axis.normalize();
        double cosTheta = Math.cos(angle);
        double sinTheta = Math.sin(angle);
        return this.scale(cosTheta)
                .add(k.cross(this).scale(sinTheta))
                .add(k.scale(k.dot(this) * (1 - cosTheta)));
    }

    private static void requireNonNull(Vector3D other) {
        if (other == null) {
            throw new IllegalArgumentException("Argument must be a non-null instance of Vector3D");
        }
    }

    @Override
    public String toString() {
        return "Vector3D(" + x + ", " + y + ", " + z + ")";
    }
}
