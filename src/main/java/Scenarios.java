import java.util.List;

/**
 * Scenarios class
 * Builds starting setups (used by the tests), and launches the numbered ships
 * S1 to S5 that the app creates with keys 1 to 5. Every
 * scenario uses the same world, the solar system from solar_system.json
 * (see World); a scenario only decides which ships exist and where they start.
 * @author Ethan Kazenske
 * @version 3.0
 * @since 2026-11-27
 */

public final class Scenarios {
    private static final double SHIP_MASS = 1000;
    /**
     * Orbit altitudes for ships S1 to S5 around Earth, in meters: the ISS's height,
     * the top of low Earth orbit, medium Earth orbit, GPS, and geostationary.
     */
    public static final double[] SHIP_ALTITUDES = { 400_000, 2_000_000, 10_000_000, 20_200_000, 35_786_000 };

    private Scenarios() {
        // Prevent instantiation
    }

    /**
     * The solar system with no ships yet.
     */
    public static Simulation solarSystem(double timeStep) {
        return new Simulation(World.loadDefault(), List.of(), timeStep);
    }

    /**
     * @return the name of ship number n, such as "S1"
     */
    public static String shipName(int number) {
        checkShipNumber(number);
        return "S" + number;
    }

    /**
     * Ship number n (1 to 5) on its circular orbit around Earth: a higher number
     * is a higher orbit. Creates the ship if it doesn't exist yet; otherwise puts
     * it back on that orbit (even after a crash), engine off and delta-v reset.
     * @return the ship
     */
    public static Spacecraft launchShip(Simulation simulation, int number) {
        if (simulation == null) {
            throw new IllegalArgumentException("Simulation cannot be null");
        }
        checkShipNumber(number);
        CelestialBody earth = simulation.getBody("Earth");
        if (earth == null) {
            throw new IllegalStateException("The world has no Earth");
        }
        // spread the starting points round the orbit so the ships don't line up
        double angle = (number - 1) * 2 * Math.PI / SHIP_ALTITUDES.length;
        Spacecraft fresh = shipInCircularOrbit(shipName(number), earth, SHIP_ALTITUDES[number - 1], angle);
        Spacecraft existing = simulation.getShip(fresh.getName());
        if (existing == null) {
            simulation.addShip(fresh);
            return fresh;
        }
        simulation.relaunch(existing, fresh.getPosition(), fresh.getVelocity());
        existing.resetDeltaV();
        return existing;
    }

    private static void checkShipNumber(int number) {
        if (number < 1 || number > SHIP_ALTITUDES.length) {
            throw new IllegalArgumentException("Ship number must be 1 to " + SHIP_ALTITUDES.length);
        }
    }

    public static Simulation lowOrbit(double timeStep) {
        List<CelestialBody> world = World.loadDefault();
        return new Simulation(world, shipInCircularOrbit("Ship", find(world, "Earth"), 400_000, 0), timeStep);
    }

    /**
     * Starts at 400 km going 15% faster than a circular orbit, so it climbs to a high apoapsis.
     */
    public static Simulation ellipticalOrbit(double timeStep) {
        List<CelestialBody> world = World.loadDefault();
        CelestialBody earth = find(world, "Earth");
        Spacecraft ship = shipInCircularOrbit("Ship", earth, 400_000, 0);
        ship.setVelocity(earth.getVelocity().add(ship.getVelocity().subtract(earth.getVelocity()).scale(1.15)));
        return new Simulation(world, ship, timeStep);
    }

    public static Simulation highOrbit(double timeStep) {
        List<CelestialBody> world = World.loadDefault();
        return new Simulation(world, shipInCircularOrbit("Ship", find(world, "Earth"), 10_000_000, 0), timeStep);
    }

    /**
     * The ship in low Earth orbit with the Moon in view (key 4). The world is the
     * same as the other scenarios; this is the usual start for a trip to the Moon.
     */
    public static Simulation earthMoon(double timeStep) {
        return lowOrbit(timeStep);
    }

    /**
     * The ship in a 100 km circular orbit around the Moon.
     */
    public static Simulation lunarOrbit(double timeStep) {
        List<CelestialBody> world = World.loadDefault();
        return new Simulation(world, shipInCircularOrbit("Ship", find(world, "Moon"), 100_000, 0), timeStep);
    }

    /**
     * Several ships at once: two in low Earth orbit on opposite sides, one in
     * geostationary orbit and one around the Moon.
     */
    public static Simulation fleet(double timeStep) {
        List<CelestialBody> world = World.loadDefault();
        CelestialBody earth = find(world, "Earth");
        CelestialBody moon = find(world, "Moon");
        List<Spacecraft> ships = List.of(
                shipInCircularOrbit("Ship 1", earth, 400_000, 0),
                shipInCircularOrbit("Ship 2", earth, 400_000, Math.PI),
                shipInCircularOrbit("Ship 3", earth, 35_786_000, Math.PI / 2),
                shipInCircularOrbit("Ship 4", moon, 100_000, 0));
        return new Simulation(world, ships, timeStep);
    }

    /**
     * A ship on a circular orbit around a body, in the plane the body itself
     * orbits in and going round the same way (in the ecliptic around Earth, in
     * Saturn's equator around Rhea). Around the top body (the Sun) that is the
     * ecliptic, counterclockwise seen from the north.
     * @param altitude height above the body's surface, in meters
     * @param angle where on the orbit to start, in radians round from the direction of +x
     */
    public static Spacecraft shipInCircularOrbit(String name, CelestialBody body, double altitude, double angle) {
        if (body == null) {
            throw new IllegalArgumentException("Body cannot be null");
        }
        double r = body.getRadius() + altitude;
        if (r <= body.getRadius()) {
            throw new IllegalArgumentException("Altitude must be above the surface");
        }
        Vector3D normal = body.getParent() == null ? Vector3D.UNIT_Z : OrbitalElements.orbitNormal(body, body.getParent());
        // angle 0 is +x laid flat onto the plane (+y if the plane stands straight up across +x)
        Vector3D zeroAngle = Vector3D.UNIT_X.projectOntoPlane(normal);
        if (zeroAngle.magnitude() < 1e-6) {
            zeroAngle = Vector3D.UNIT_Y.projectOntoPlane(normal);
        }
        Vector3D direction = zeroAngle.normalize().rotateAbout(normal, angle);
        double speed = Math.sqrt(Constants.GRAVITATIONAL_CONSTANT * body.getMass() / r);
        return new Spacecraft(name, SHIP_MASS, body.getPosition().add(direction.scale(r)),
                body.getVelocity().add(normal.cross(direction).scale(speed)));
    }

    private static CelestialBody find(List<CelestialBody> world, String name) {
        for (CelestialBody body : world) {
            if (body.getName().equals(name)) {
                return body;
            }
        }
        throw new IllegalStateException("The world has no body named " + name);
    }
}
