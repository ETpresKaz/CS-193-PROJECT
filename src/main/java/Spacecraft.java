/**
 * Spacecraft class extends Body
 * Represents a spacecraft in the simulation
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-11-27
 */

public class Spacecraft extends Body {
    public static final double THRUST_ACCELERATION = 10.0;
    private static final Vector2D DEFAULT_HEADING = new Vector2D(0, 1);
    private BurnMode burnMode = BurnMode.NONE;
    // unit vector the nose points along; stays fixed in space until a burn turns the ship
    private Vector2D heading;
    // delta-v spent over the whole flight, and in the current (or most recent) burn
    private double totalDeltaV = 0.0;
    private double burnDeltaV = 0.0;
    // fraction of full thrust, 0 to 1 (the autopilot uses it to finish a burn exactly)
    private double throttle = 1.0;
    // the body burns are measured against, if not the one the ship is orbiting
    private CelestialBody burnReference;

    public Spacecraft(String name, double mass, Vector2D position, Vector2D velocity) {
        super(name, mass, position, velocity);
        // start pointed along the initial velocity, or straight up if not moving
        this.heading = velocity.magnitudeSquared() == 0 ? DEFAULT_HEADING : velocity.normalize();
    }

    public Spacecraft(String name, double mass) {
        super(name, mass);
        this.heading = DEFAULT_HEADING;
    }

    public Vector2D getHeading() {
        return heading;
    }

    /**
     * Points the ship along a direction. The direction is normalized; a zero vector is ignored.
     */
    public void setHeading(Vector2D direction) {
        if (direction == null) {
            throw new IllegalArgumentException("Heading cannot be null");
        }
        if (direction.magnitudeSquared() == 0) {
            return;
        }
        this.heading = direction.normalize();
    }

    public BurnMode getBurnMode() {
        return burnMode;
    }

    public void setBurnMode(BurnMode burnMode) {
        if (burnMode == null) {
            throw new IllegalArgumentException("Burn mode cannot be null");
        }
        if (burnMode != BurnMode.NONE && burnMode != this.burnMode) {
            // a new burn starts counting from zero; the last one stays readable after it ends
            this.burnDeltaV = 0.0;
        }
        this.burnMode = burnMode;
    }

    /**
     * Adds delta-v spent by the engine (thrust acceleration times time).
     */
    public void recordDeltaV(double deltaV) {
        if (deltaV < 0 || Double.isNaN(deltaV)) {
            throw new IllegalArgumentException("Delta-v cannot be negative");
        }
        totalDeltaV += deltaV;
        burnDeltaV += deltaV;
    }

    /**
     * Zeroes the delta-v counters, for a ship starting a fresh flight.
     */
    public void resetDeltaV() {
        totalDeltaV = 0.0;
        burnDeltaV = 0.0;
    }

    public double getTotalDeltaV() {
        return totalDeltaV;
    }

    /**
     * @return delta-v spent in the current burn, or the most recent one if the engine is off
     */
    public double getBurnDeltaV() {
        return burnDeltaV;
    }

    /**
     * @return seconds of full thrust needed to change speed by deltaV
     */
    public static double burnDuration(double deltaV) {
        return Math.abs(deltaV) / THRUST_ACCELERATION;
    }

    public Vector2D getThrustAcceleration(Body planet) {
        if (planet == null) {
            throw new IllegalArgumentException("Planet cannot be null");
        }
        if (burnMode == BurnMode.NONE) {
            return new Vector2D(0, 0);
        }
        Vector2D direction;
        if (burnMode == BurnMode.PROGRADE || burnMode == BurnMode.RETROGRADE) {
            // prograde is measured against the body being orbited, which may itself be moving
            Vector2D relativeVelocity = getVelocity().subtract(planet.getVelocity());
            if (relativeVelocity.magnitude() == 0) {
                return new Vector2D(0, 0);
            }
            direction = relativeVelocity.normalize();
        } else {
            direction = getPosition().subtract(planet.getPosition()).normalize();
        }
        if (burnMode == BurnMode.RETROGRADE || burnMode == BurnMode.RADIAL_IN) {
            direction = direction.negate();
        }

        return direction.scale(THRUST_ACCELERATION * throttle);
    }

    public double getThrottle() {
        return throttle;
    }

    /**
     * @return the body burns are measured against instead of the one being orbited, or null
     */
    public CelestialBody getBurnReference() {
        return burnReference;
    }

    /**
     * Measures prograde/retrograde/radial against this body instead of the one being
     * orbited (used to start slowing down for a small moon before reaching it), or null to undo.
     */
    public void setBurnReference(CelestialBody burnReference) {
        this.burnReference = burnReference;
    }

    public void setThrottle(double throttle) {
        if (Double.isNaN(throttle) || throttle < 0 || throttle > 1) {
            throw new IllegalArgumentException("Throttle must be between 0 and 1");
        }
        this.throttle = throttle;
    }

    @Override
    public String toString() {
        return "Spacecraft " + super.toString() + ", burnMode=" + burnMode;
    }
}
