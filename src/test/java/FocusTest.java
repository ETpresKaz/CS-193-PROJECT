import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * FocusTest
 * JUnit 5 tests for Focus and Suggestion: what the camera can focus on, the
 * "/" search list, and which ships are drawn.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */
public class FocusTest {

    @Test
    public void shipOnlyWhenFocusedOnShipTest() {
        Simulation simulation = Scenarios.fleet(1.0);
        assertSame(simulation.getShip(), Focus.ship(simulation.getShip()));
        assertNull(Focus.ship(simulation.getBody("Earth")));
        assertNull(Focus.ship(null));
    }

    @Test
    public void onlyFocusedOrTransferringShipsAreVisibleTest() {
        Simulation simulation = Scenarios.fleet(1.0);
        List<Spacecraft> ships = simulation.getShips();
        Spacecraft second = ships.get(1);
        Spacecraft fourth = ships.get(3);
        // focused on a ship, nothing transferring: just that ship
        assertEquals(List.of(second), Focus.visibleShips(ships, second, ship -> false));
        // focused on a planet: no ships at all
        assertEquals(List.of(), Focus.visibleShips(ships, simulation.getBody("Earth"), ship -> false));
        // a ship flying a transfer shows even when it is not focused
        assertEquals(List.of(second, fourth), Focus.visibleShips(ships, second, ship -> ship == fourth));
        assertEquals(List.of(fourth), Focus.visibleShips(ships, simulation.getBody("Moon"), ship -> ship == fourth));
        assertThrows(IllegalArgumentException.class, () -> Focus.visibleShips(null, second, ship -> false));
    }

    @Test
    public void otherShipsOnScreenShowWhileAShipIsFocusedTest() {
        Simulation simulation = Scenarios.fleet(1.0);
        List<Spacecraft> ships = simulation.getShips();
        Spacecraft first = ships.get(0);
        Spacecraft third = ships.get(2);
        // focused on a ship: every ship on screen shows
        assertEquals(ships, Focus.visibleShips(ships, first, ship -> false, ship -> true));
        assertEquals(List.of(first, third), Focus.visibleShips(ships, first, ship -> false, ship -> ship == third));
        // the focused ship shows even if the camera has not caught up with it yet
        assertEquals(List.of(first), Focus.visibleShips(ships, first, ship -> false, ship -> false));
        // focused on a planet: being on screen is not enough
        assertEquals(List.of(), Focus.visibleShips(ships, simulation.getBody("Earth"), ship -> false, ship -> true));
    }

    @Test
    public void nextWrapsRoundTest() {
        List<String> items = List.of("a", "b", "c");
        assertEquals("b", Focus.next(items, "a"));
        assertEquals("a", Focus.next(items, "c"));
        assertEquals("a", Focus.next(items, "missing"));
        assertThrows(IllegalArgumentException.class, () -> Focus.next(List.of(), "a"));
    }

    @Test
    public void targetsAreShipsThenBodiesTest() {
        Simulation simulation = Scenarios.fleet(1.0);
        List<Body> targets = Focus.targets(simulation);
        assertEquals(simulation.getShips().size() + simulation.getCelestialBodies().size(), targets.size());
        assertSame(simulation.getShip(), targets.get(0));
        assertSame(simulation.getBody("Sun"), targets.get(simulation.getShips().size()));
    }

    @Test
    public void findIgnoresCaseTest() {
        Simulation simulation = Scenarios.fleet(1.0);
        assertSame(simulation.getBody("Jupiter"), Focus.find(simulation, "jupiter"));
        assertSame(simulation.getBody("Moon"), Focus.find(simulation, "  MOON "));
        assertSame(simulation.getShips().get(2), Focus.find(simulation, "ship 3"));
        assertNull(Focus.find(simulation, "Pluto"));
        assertNull(Focus.find(simulation, null));
    }

    @Test
    public void describeTest() {
        Simulation simulation = Scenarios.fleet(1.0);
        assertEquals("star", Focus.describe(simulation, simulation.getBody("Sun")));
        assertEquals("planet", Focus.describe(simulation, simulation.getBody("Mars")));
        assertEquals("moon of Jupiter", Focus.describe(simulation, simulation.getBody("Io")));
        assertEquals("ship orbiting Earth", Focus.describe(simulation, simulation.getShip()));
        assertEquals("ship orbiting Moon", Focus.describe(simulation, simulation.getShips().get(3)));
    }

    @Test
    public void searchSuggestionsTest() {
        Simulation simulation = Scenarios.fleet(1.0);
        // everything when nothing is typed
        assertEquals(Focus.targets(simulation).size(), Focus.searchSuggestions(simulation, "").size());
        // names that start with the text come first, then names that contain it
        List<String> names = Focus.searchSuggestions(simulation, "e").stream().map(Suggestion::name).toList();
        assertEquals(List.of("Earth", "Europa", "Enceladus"), names.subList(0, 3));
        assertTrue(names.contains("Mercury"));
        assertFalse(names.contains("Io"));
        List<Suggestion> jup = Focus.searchSuggestions(simulation, "JUP");
        assertEquals(List.of(new Suggestion("Jupiter", "planet")), jup);
        assertTrue(Focus.searchSuggestions(simulation, "zzz").isEmpty());
    }

    @Test
    public void suggestionTest() {
        assertEquals("Moon  -  moon of Earth", new Suggestion("Moon", "moon of Earth").toString());
        assertThrows(IllegalArgumentException.class, () -> new Suggestion("", "x"));
        assertThrows(IllegalArgumentException.class, () -> new Suggestion("a", null));
        List<Suggestion> all = List.of(new Suggestion("Alpha", ""), new Suggestion("Beta", ""), new Suggestion("Gamma", ""));
        assertEquals(List.of(new Suggestion("Alpha", ""), new Suggestion("Beta", ""), new Suggestion("Gamma", "")),
                Suggestion.filter(all, "a"));
        assertEquals(List.of(new Suggestion("Beta", "")), Suggestion.filter(all, "be"));
        assertEquals(all, Suggestion.filter(all, null));
    }

    @Test
    public void launchedShipsAreSearchableTest() {
        Simulation simulation = Scenarios.solarSystem(1.0);
        assertTrue(Focus.searchSuggestions(simulation, "S1").isEmpty());
        Scenarios.launchShip(simulation, 1);
        Scenarios.launchShip(simulation, 3);
        assertEquals(List.of(new Suggestion("S1", "ship orbiting Earth")), Focus.searchSuggestions(simulation, "s1"));
        List<String> names = Focus.searchSuggestions(simulation, "s").stream().map(Suggestion::name).toList();
        assertEquals(List.of("S1", "S3", "Sun", "Saturn"), names.subList(0, 4));
        assertSame(simulation.getShip("S3"), Focus.find(simulation, "s3"));
    }
}
