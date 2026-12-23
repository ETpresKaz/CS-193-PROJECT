
/**
 * Body class
 * Represents a body in the simulation
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-11-05
 */

public class Body {
    private String name;
    private double mass;
    private Vector3D position;
    private Vector3D velocity;
    private Vector3D acceleration;

    public Body(String name, double mass, Vector3D position, Vector3D velocity) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("Name cannot be null or empty");
        }
        if (mass <= 0) {
            throw new IllegalArgumentException("Mass must be positive");
        }
        if (position == null) {
            throw new IllegalArgumentException("Position cannot be null");
        }
        if (velocity == null) {
            throw new IllegalArgumentException("Velocity cannot be null");
        }
        this.name = name;
        this.mass = mass;
        this.position = position;
        this.velocity = velocity;
        this.acceleration = new Vector3D(0, 0);
    }

    public Body(String name, double mass) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("Name cannot be null or empty");
        }
        if (mass <= 0) {
            throw new IllegalArgumentException("Mass must be positive");
        }
        this.name = name;
        this.mass = mass;
        this.position = new Vector3D(0, 0);
        this.velocity = new Vector3D(0, 0);
        this.acceleration = new Vector3D(0, 0);
    }

    public String getName() {
        return this.name;
    }

    public double getMass() {
        return this.mass;
    }

    public Vector3D getPosition() {
        return this.position;
    }

    public Vector3D getVelocity() {
        return this.velocity;
    }

    public Vector3D getAcceleration() {
        return this.acceleration;
    }

    public void setPosition(Vector3D position) {
        if (position == null) {
            throw new IllegalArgumentException("Position cannot be null");
        }
        this.position = position;
    }

    public void setVelocity(Vector3D velocity) {
        if (velocity == null) {
            throw new IllegalArgumentException("Velocity cannot be null");
        }
        this.velocity = velocity;
    }

    public void setAcceleration(Vector3D acceleration) {
        if (acceleration == null) {
            throw new IllegalArgumentException("Acceleration cannot be null");
        }
        this.acceleration = acceleration;
    }

    @Override
    public String toString() {
        return "Body name=" + name + ", mass=" + mass + ", position=" + position +
                ", velocity=" + velocity + ", acceleration=" + acceleration;
    }
}
