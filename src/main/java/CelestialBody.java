/**
 * CelestialBody class extends Body
 * Represents a Celestial Body in the simulation: a planet, moon or any other
 * body with a surface. Each body can name the body it orbits (its parent),
 * which builds a hierarchy such as Earth -> Moon. A body with no parent
 * orbits the simulation's central body (or is the central body itself).
 * @author Ethan Kazenske
 * @version 2.0
 * @since 2026-11-05
 */

public class CelestialBody extends Body {
    private final double radius;
    private final CelestialBody parent;
    // display color as a web hex string such as "#2E7FD9", or null for the default
    private final String color;

    public CelestialBody(String name, double mass, Vector3D position, Vector3D velocity, double radius) {
        this(name, mass, position, velocity, radius, null);
    }

    /**
     * @param parent the body this one orbits, or null for the central body (or a body orbiting it)
     */
    public CelestialBody(String name, double mass, Vector3D position, Vector3D velocity, double radius,
            CelestialBody parent) {
        this(name, mass, position, velocity, radius, parent, null);
    }

    /**
     * @param color display color as a hex string such as "#2E7FD9", or null for the default
     */
    public CelestialBody(String name, double mass, Vector3D position, Vector3D velocity, double radius,
            CelestialBody parent, String color) {
        if (radius <= 0) {
            throw new IllegalArgumentException("Radius must be positive");
        }
        if (color != null && !color.matches("#[0-9A-Fa-f]{6}")) {
            throw new IllegalArgumentException("Color must look like #RRGGBB");
        }
        super(name, mass, position, velocity);
        this.radius = radius;
        this.parent = parent;
        this.color = color;
    }

    public CelestialBody(String name, double mass, double radius) {
        if (radius <= 0) {
            throw new IllegalArgumentException("Radius must be positive");
        }
        super(name, mass);
        this.radius = radius;
        this.parent = null;
        this.color = null;
    }

    /**
     * Makes a body on a circular orbit around a parent, counterclockwise.
     * Uses the two-body relative speed v = sqrt(G (M + m) / d), so the pair
     * stays circular even when the new body is heavy compared to its parent.
     * @param distance center-to-center distance from the parent, in meters
     * @param angle where on the orbit to start, in radians counterclockwise from +x
     */
    public static CelestialBody inCircularOrbit(String name, double mass, double radius,
            CelestialBody parent, double distance, double angle) {
        if (parent == null) {
            throw new IllegalArgumentException("Parent cannot be null");
        }
        if (distance <= 0) {
            throw new IllegalArgumentException("Distance must be positive");
        }
        Vector3D direction = new Vector3D(Math.cos(angle), Math.sin(angle));
        double speed = Math.sqrt(Constants.GRAVITATIONAL_CONSTANT * (parent.getMass() + mass) / distance);
        Vector3D position = parent.getPosition().add(direction.scale(distance));
        Vector3D velocity = parent.getVelocity().add(direction.rotateAboutZ(Math.PI / 2).scale(speed));
        return new CelestialBody(name, mass, position, velocity, radius, parent);
    }

    /**
     * @return the display color as "#RRGGBB", or null if none was given
     */
    public String getColor() {
        return this.color;
    }

    public double getRadius() {
        return this.radius;
    }

    /**
     * @return the body this one orbits as it was declared, or null if none was given
     */
    public CelestialBody getParent() {
        return this.parent;
    }

    @Override
    public String toString() {
        return "Celestial "+ super.toString() + ", radius=" + radius
                + (parent == null ? "" : ", parent=" + parent.getName());
    }
}
