import java.util.List;

/**
 * Scenarios class
 * Builds the starting setups the user can load with keys 1 to 5.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-11-27
 */

public final class Scenarios {
    private static final double SHIP_MASS = 1000;

    private Scenarios() {
        // Prevent instantiation
    }

    public static Simulation lowOrbit(double timeStep) {
        double r = Constants.EARTH_RADIUS + 400_000;
        return build(r, circularSpeed(r), timeStep);
    }

    public static Simulation ellipticalOrbit(double timeStep) {
        double r = Constants.EARTH_RADIUS + 400_000;
        return build(r, circularSpeed(r) * 1.15, timeStep);
    }

    public static Simulation highOrbit(double timeStep) {
        double r = Constants.EARTH_RADIUS + 10_000_000;
        return build(r, circularSpeed(r), timeStep);
    }

    /**
     * Earth and Moon pulling on each other, with the ship in low Earth orbit.
     * The Moon starts above Earth moving counterclockwise. Earth is given a
     * small opposite velocity so the total momentum of the system is zero,
     * which keeps the barycenter fixed instead of drifting off screen.
     */
    public static Simulation earthMoon(double timeStep) {
        return earthMoonSystem(timeStep, false);
    }

    /**
     * Same Earth-Moon system, but the ship starts in a 100 km circular orbit around the Moon.
     */
    public static Simulation lunarOrbit(double timeStep) {
        return earthMoonSystem(timeStep, true);
    }

    private static Simulation earthMoonSystem(double timeStep, boolean shipAtMoon) {
        double moonDistance = Constants.MOON_ORBIT_RADIUS;
        double totalMass = Constants.EARTH_MASS + Constants.MOON_MASS;
        // relative circular speed of the Moon around Earth (two-body problem)
        double relativeSpeed = Math.sqrt(Constants.GRAVITATIONAL_CONSTANT * totalMass / moonDistance);
        CelestialBody earth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector2D(0, 0), new Vector2D(0, 0), Constants.EARTH_RADIUS);
        CelestialBody moon = new CelestialBody("Moon", Constants.MOON_MASS, new Vector2D(0, moonDistance), new Vector2D(-relativeSpeed, 0), Constants.MOON_RADIUS);

        Spacecraft ship;
        if (shipAtMoon) {
            double shipRadius = Constants.MOON_RADIUS + 100_000;
            double speed = Math.sqrt(Constants.GRAVITATIONAL_CONSTANT * Constants.MOON_MASS / shipRadius);
            ship = new Spacecraft("Ship", SHIP_MASS, moon.getPosition().add(new Vector2D(shipRadius, 0)),
                    moon.getVelocity().add(new Vector2D(0, speed)));
        } else {
            double shipRadius = Constants.EARTH_RADIUS + 400_000;
            ship = new Spacecraft("Ship", SHIP_MASS, new Vector2D(shipRadius, 0), new Vector2D(0, circularSpeed(shipRadius)));
        }

        // shift everything into the zero-momentum frame: subtract the
        // center-of-mass velocity from every body
        Vector2D momentum = moon.getVelocity().scale(moon.getMass()).add(ship.getVelocity().scale(ship.getMass()));
        Vector2D centerOfMassVelocity = momentum.scale(1.0 / (totalMass + ship.getMass()));
        earth.setVelocity(earth.getVelocity().subtract(centerOfMassVelocity));
        moon.setVelocity(moon.getVelocity().subtract(centerOfMassVelocity));
        ship.setVelocity(ship.getVelocity().subtract(centerOfMassVelocity));

        return new Simulation(List.of(earth, moon), ship, timeStep);
    }

    private static double circularSpeed(double r) {
        return Math.sqrt(Constants.GRAVITATIONAL_CONSTANT * Constants.EARTH_MASS / r);
    }

    private static Simulation build(double r, double speed, double timeStep) {
        CelestialBody earth = new CelestialBody("Earth", Constants.EARTH_MASS, new Vector2D(0, 0), new Vector2D(0, 0), Constants.EARTH_RADIUS);
        Spacecraft ship = new Spacecraft("Ship", SHIP_MASS, new Vector2D(r, 0), new Vector2D(0, speed));
        return new Simulation(earth, ship, timeStep);
    }
}
