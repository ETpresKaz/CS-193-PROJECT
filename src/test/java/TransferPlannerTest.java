import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * TransferPlannerTest
 * JUnit 5 tests for TransferPlanner: every kind of query typed into the T search.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */
public class TransferPlannerTest {

    private static final double DAY = 86400.0;

    private static TransferPlanner.Plan fromLowOrbit(String query) {
        Simulation simulation = Scenarios.lowOrbit(1.0);
        return TransferPlanner.plan(simulation, simulation.getShip(), query);
    }

    private static String error(Simulation simulation, String query) {
        return assertThrows(IllegalArgumentException.class,
                () -> TransferPlanner.plan(simulation, simulation.getShip(), query)).getMessage();
    }

    @Test
    public void parseAltitudeTest() {
        assertEquals(35_786_000, TransferPlanner.parseAltitude("35786 km"), 1e-6);
        assertEquals(35_786_000, TransferPlanner.parseAltitude("35786KM"), 1e-6);
        assertEquals(500_000, TransferPlanner.parseAltitude("500"), 1e-6);
        assertEquals(2_000_000, TransferPlanner.parseAltitude("2,000 km"), 1e-6);
        assertEquals(1_500, TransferPlanner.parseAltitude("1500 m"), 1e-6);
        assertEquals(1_250, TransferPlanner.parseAltitude("1.25"), 1e-6);
        assertNull(TransferPlanner.parseAltitude("Moon"));
        assertNull(TransferPlanner.parseAltitude("-5"));
    }

    @Test
    public void altitudeToGeostationaryTest() {
        TransferPlanner.Plan plan = fromLowOrbit("35786 km");
        assertEquals(TransferPlanner.Kind.ALTITUDE, plan.getKind());
        assertNull(plan.getTarget());
        // the classic 400 km to geostationary numbers
        assertEquals(2_399.4, plan.getDepartureDeltaV(), 1.0);
        assertEquals(1_457, plan.getArrivalDeltaV(), 2.0);
        assertEquals(5.3 * 3600, plan.getTransferTime(), 0.1 * 3600);
        assertTrue(plan.getLines().get(1).highlight(), "burn 1 is now");
    }

    @Test
    public void altitudeDownIsRetrogradeTest() {
        Simulation simulation = Scenarios.highOrbit(1.0);
        TransferPlanner.Plan plan = TransferPlanner.plan(simulation, simulation.getShip(), "400");
        assertTrue(plan.getDepartureDeltaV() < 0);
        assertTrue(plan.getArrivalDeltaV() < 0);
    }

    @Test
    public void earthToMoonTest() {
        TransferPlanner.Plan plan = fromLowOrbit("moon");
        assertEquals(TransferPlanner.Kind.TO_MOON, plan.getKind());
        assertEquals("Moon", plan.getTarget().getName());
        // about 3.1 km/s to leave and 0.8 km/s to stop, a trip of about 5 days
        assertEquals(3_100, plan.getDepartureDeltaV(), 150);
        assertEquals(800, -plan.getArrivalDeltaV(), 150);
        assertEquals(5 * DAY, plan.getTransferTime(), 0.5 * DAY);
    }

    @Test
    public void moonBackToEarthTest() {
        Simulation simulation = Scenarios.lunarOrbit(1.0);
        TransferPlanner.Plan plan = TransferPlanner.plan(simulation, simulation.getShip(), "Earth");
        assertEquals(TransferPlanner.Kind.TO_PARENT, plan.getKind());
        // about 0.8 km/s to leave low lunar orbit, about 3.1 km/s to stop in low Earth orbit
        assertEquals(850, plan.getDepartureDeltaV(), 200);
        assertEquals(3_100, -plan.getArrivalDeltaV(), 200);
        assertEquals(5 * DAY, plan.getTransferTime(), 0.5 * DAY);
    }

    @Test
    public void earthToMarsTest() {
        TransferPlanner.Plan plan = fromLowOrbit("Mars");
        assertEquals(TransferPlanner.Kind.TO_SIBLING, plan.getKind());
        assertEquals("Mars", plan.getTarget().getName());
        // about 3.6 km/s from low Earth orbit, 7 to 9 months of coasting, about 2 km/s to stop
        assertEquals(3_600, plan.getDepartureDeltaV(), 400);
        assertTrue(plan.getTransferTime() > 200 * DAY && plan.getTransferTime() < 300 * DAY,
                "transfer " + plan.getTransferTime() / DAY + " days");
        assertEquals(2_100, -plan.getArrivalDeltaV(), 500);
        // a window comes round within one synodic period (about 780 days)
        assertTrue(plan.getTimeToWindow() >= 0 && plan.getTimeToWindow() < 780 * DAY);
    }

    @Test
    public void earthToVenusGoesInwardTest() {
        TransferPlanner.Plan plan = fromLowOrbit("venus");
        assertEquals(TransferPlanner.Kind.TO_SIBLING, plan.getKind());
        assertEquals(3_500, plan.getDepartureDeltaV(), 400);
        assertTrue(plan.getLines().stream().anyMatch(line -> line.text().contains("backwards along Earth")));
        assertEquals(146 * DAY, plan.getTransferTime(), 10 * DAY);
    }

    @Test
    public void prefixPicksTheOnlyMatchTest() {
        assertEquals("Mars", fromLowOrbit("Ma").getTarget().getName());
        assertEquals("Jupiter", fromLowOrbit("JUPITER").getTarget().getName());
    }

    @Test
    public void errorsTest() {
        Simulation simulation = Scenarios.lowOrbit(1.0);
        assertTrue(error(simulation, "Earth").startsWith("Already orbiting Earth"));
        assertTrue(error(simulation, "Io").startsWith("No direct transfer from Earth to Io"));
        assertEquals("Nothing called \"Pluto\"", error(simulation, "Pluto"));
        assertTrue(error(simulation, "e").contains("could be"));
        assertEquals("Type a body or an altitude", error(simulation, "  "));
        assertEquals("Altitude must be above the surface", error(simulation, "0"));
        // a ship on an escape path has no orbit to start from
        Spacecraft ship = simulation.getShip();
        CelestialBody earth = simulation.getBody("Earth");
        ship.setVelocity(earth.getVelocity().add(ship.getVelocity().subtract(earth.getVelocity()).scale(2)));
        assertTrue(error(simulation, "Moon").contains("not in a closed orbit"));
    }

    @Test
    public void suggestionsTest() {
        Simulation simulation = Scenarios.lowOrbit(1.0);
        Spacecraft ship = simulation.getShip();
        List<Suggestion> all = TransferPlanner.suggestions(simulation, ship, "");
        List<String> names = all.stream().map(Suggestion::name).toList();
        // the Moon, the Sun (Earth's parent), and the other planets
        assertEquals("Moon", names.get(0));
        assertTrue(names.containsAll(List.of("Sun", "Mercury", "Venus", "Mars", "Jupiter", "Neptune")));
        assertFalse(names.contains("Earth"));
        assertFalse(names.contains("Io"));
        assertEquals(new Suggestion("Moon", "moon of Earth"), all.get(0));
        assertEquals(List.of(new Suggestion("Mars", "orbits Sun like Earth")), TransferPlanner.suggestions(simulation, ship, "mar"));
        assertEquals(List.of(new Suggestion("500 km", "altitude above Earth")), TransferPlanner.suggestions(simulation, ship, "500 km"));
        // every suggestion makes a plan
        for (Suggestion suggestion : all) {
            assertNotNull(TransferPlanner.plan(simulation, ship, suggestion.name()), suggestion.name());
        }
    }

    @Test
    public void captureAltitudeTest() {
        Simulation simulation = Scenarios.lowOrbit(1.0);
        assertEquals(100_000, TransferPlanner.captureAltitude(simulation.getBody("Moon")), 1e-6);
        assertEquals(0.05 * Constants.EARTH_RADIUS, TransferPlanner.captureAltitude(simulation.getBody("Earth")), 1e-6);
    }

    @Test
    public void formatDurationTest() {
        assertEquals("0d 00:00:00", Format.duration(0));
        assertEquals("1d 01:01:01", Format.duration(DAY + 3661));
        assertEquals("never", Format.duration(Double.POSITIVE_INFINITY));
        assertEquals("0d 00:00:00", Format.duration(-5));
    }

    @Test
    public void altitudeOutsideSphereOfInfluenceTest() {
        Simulation simulation = Scenarios.lowOrbit(1.0);
        // Earth's sphere of influence reaches about 925,000 km
        assertTrue(error(simulation, "2000000 km").startsWith("That is outside Earth's sphere of influence"));
        assertEquals(500_000, fromLowOrbit("500").getTargetAltitude(), 1e-6);
        assertEquals(100_000, fromLowOrbit("Moon").getTargetAltitude(), 1e-6);
    }

    @Test
    public void smallMoonCaptureAltitudeTest() {
        Simulation simulation = Scenarios.solarSystem(1.0);
        assertEquals(100_000, TransferPlanner.captureAltitude(simulation.getBody("Moon")), 1e-6);
        assertEquals(0.05 * simulation.getBody("Earth").getRadius(), TransferPlanner.captureAltitude(simulation.getBody("Earth")), 1e-6);
        // small moons get a lower orbit: a fifth of the radius
        CelestialBody enceladus = simulation.getBody("Enceladus");
        assertEquals(0.2 * enceladus.getRadius(), TransferPlanner.captureAltitude(enceladus), 1e-6);
    }
}
