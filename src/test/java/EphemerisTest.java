import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * EphemerisTest class
 * Tests the planet forecast against the simulation it was made from.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */
public class EphemerisTest {

    private static Vector3D barycenter(CelestialBody... bodies) {
        double mass = 0;
        Vector3D sum = new Vector3D(0, 0);
        for (CelestialBody body : bodies) {
            mass += body.getMass();
            sum = sum.add(body.getPosition().scale(body.getMass()));
        }
        return sum.scale(1 / mass);
    }

    @Test
    public void entriesAreTheSunAndPlanetsTest() {
        Simulation simulation = Scenarios.solarSystem(60);
        Ephemeris ephemeris = Ephemeris.of(simulation, 10 * 86400);
        assertEquals(9, ephemeris.size());
        assertEquals("Sun", ephemeris.getBodies().get(0).getName());
        assertEquals(3, ephemeris.indexOf(simulation.getBody("Earth")));
        // a moon is part of its planet's entry, not one of its own
        assertEquals(-1, ephemeris.indexOf(simulation.getBody("Moon")));
        // Earth's entry carries the Moon's mass too
        double earthAndMoon = simulation.getBody("Earth").getMass() + simulation.getBody("Moon").getMass();
        assertEquals(Constants.GRAVITATIONAL_CONSTANT * earthAndMoon, ephemeris.getGm(3), 1e3);
        assertEquals(simulation.getBody("Earth").getRadius(), ephemeris.getRadius(3));
        assertTrue(ephemeris.getEndTime() >= 10 * 86400);
    }

    @Test
    public void startsWhereTheBodiesAreTest() {
        Simulation simulation = Scenarios.solarSystem(60);
        Ephemeris ephemeris = Ephemeris.of(simulation, 10 * 86400);
        CelestialBody earth = simulation.getBody("Earth");
        CelestialBody moon = simulation.getBody("Moon");
        assertEquals(0, ephemeris.positionAt(3, 0).distanceTo(barycenter(earth, moon)), 1e-3);
        assertEquals(0, ephemeris.positionAt(0, 0).distanceTo(simulation.getCentralBody().getPosition()), 1e-3);
    }

    @Test
    public void matchesTheSimulationTest() {
        // after 100 days the forecast (one sample a day, in between by interpolation)
        // still agrees with the full simulation: Mercury, the hardest, to about 7 km
        Simulation simulation = Scenarios.solarSystem(300);
        Ephemeris ephemeris = Ephemeris.of(simulation, 120 * 86400);
        simulation.start();
        double end = 100.5 * 86400;
        while (simulation.getSimulationTime() < end - 1e-6) {
            simulation.update();
        }
        double time = simulation.getSimulationTime();
        CelestialBody mercury = simulation.getBody("Mercury");
        CelestialBody earth = simulation.getBody("Earth");
        CelestialBody moon = simulation.getBody("Moon");
        assertEquals(0, ephemeris.positionAt(1, time).distanceTo(mercury.getPosition()), 20_000);
        // Earth and the Moon as one point is a touch rougher: the Sun pulls them slightly
        // differently, which nudges their shared center (about 20 km in 100 days)
        assertEquals(0, ephemeris.positionAt(3, time).distanceTo(barycenter(earth, moon)), 50_000);
        assertEquals(0, ephemeris.velocityAt(1, time).distanceTo(mercury.getVelocity()), 0.05);
    }

    @Test
    public void rejectsTimesOutsideTheForecastTest() {
        Simulation simulation = Scenarios.solarSystem(60);
        Ephemeris ephemeris = Ephemeris.of(simulation, 2 * 86400);
        assertThrows(IllegalArgumentException.class, () -> ephemeris.positionAt(1, -86400));
        assertThrows(IllegalArgumentException.class, () -> ephemeris.positionAt(1, ephemeris.getEndTime() + 86400));
        assertThrows(IllegalArgumentException.class, () -> Ephemeris.of(simulation, 0));
        assertThrows(IllegalArgumentException.class, () -> Ephemeris.of(simulation, 300 * 365.25 * 86400));
        assertThrows(IllegalArgumentException.class, () -> Ephemeris.of(null, 86400));
    }

    @Test
    public void centeredOnAPlanetTest() {
        Simulation simulation = Scenarios.solarSystem(60);
        Ephemeris jupiter = Ephemeris.of(simulation, simulation.getBody("Jupiter"), 5 * 86400);
        // Jupiter, its four big moons, then the Sun
        assertEquals(java.util.List.of("Jupiter", "Io", "Europa", "Ganymede", "Callisto", "Sun"),
                jupiter.getBodies().stream().map(Body::getName).toList());
        // sampled 100 times an Io orbit (1.77 days), not once a day
        assertEquals(1.769 * 86400 / 100, jupiter.getSampleInterval(), 30);
        assertEquals(Ephemeris.MAX_SAMPLE_INTERVAL > jupiter.getSampleInterval(), true);
        // Io keeps going round Jupiter in the forecast
        double t = 1.769 * 86400;
        Vector3D start = jupiter.positionAt(1, 0).subtract(jupiter.positionAt(0, 0));
        Vector3D later = jupiter.positionAt(1, t).subtract(jupiter.positionAt(0, t));
        assertEquals(0, start.distanceTo(later), 2_000_000);
    }

    @Test
    public void forecastsHeightAboveTheEclipticTest() {
        // Mercury's orbit is tilted 7 degrees, so it rises and sinks out of the xy plane
        Simulation simulation = Scenarios.solarSystem(300);
        Ephemeris ephemeris = Ephemeris.of(simulation, 50 * 86400);
        CelestialBody mercury = simulation.getBody("Mercury");
        simulation.start();
        // run until Mercury is more than 3 million km above or below the ecliptic (it peaks near 7 million)
        Vector3D actual = mercury.getPosition().subtract(simulation.getCentralBody().getPosition());
        while (Math.abs(actual.getZ()) < 3e9 && simulation.getSimulationTime() < 45 * 86400) {
            simulation.update();
            actual = mercury.getPosition().subtract(simulation.getCentralBody().getPosition());
        }
        assertTrue(Math.abs(actual.getZ()) >= 3e9, "Mercury should leave the ecliptic: " + actual.getZ());
        double time = simulation.getSimulationTime();
        Vector3D forecast = ephemeris.positionAt(1, time).subtract(ephemeris.positionAt(0, time));
        assertEquals(actual.getZ(), forecast.getZ(), 20_000);
        assertEquals(mercury.getVelocity().getZ() - simulation.getCentralBody().getVelocity().getZ(),
                ephemeris.velocityAt(1, time).getZ() - ephemeris.velocityAt(0, time).getZ(), 0.05);
    }
}
