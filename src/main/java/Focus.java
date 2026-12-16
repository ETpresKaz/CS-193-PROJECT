import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Focus class
 * Rules for what the camera is focused on and what that means: the "/" search
 * list, which ships are drawn, and which ship the keys fly.
 *
 * A ship is only drawn while it is focused or flying a transfer, so the screen
 * stays clear when there are many ships. The keys (WASD, autopilot, transfer
 * planner) only control a ship while it is focused.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */

public final class Focus {

    private Focus() {
        // Prevent instantiation
    }

    /**
     * @return the focused ship, or null if the focus is a planet, moon or nothing
     */
    public static Spacecraft ship(Body focus) {
        return focus instanceof Spacecraft ship ? ship : null;
    }

    /**
     * @param transferring whether a ship is flying a transfer (its autopilot is active)
     * @return the ships to draw: the focused one plus any flying a transfer, in list order
     */
    public static List<Spacecraft> visibleShips(List<Spacecraft> ships, Body focus, Predicate<Spacecraft> transferring) {
        return visibleShips(ships, focus, transferring, ship -> false);
    }

    /**
     * While a ship is focused, every other ship on screen is drawn too, so the
     * whole fleet around a planet or moon shows. Focused on a planet or moon,
     * only ships flying a transfer are drawn.
     * @param transferring whether a ship is flying a transfer (its autopilot is active)
     * @param onScreen whether a ship is inside the view
     * @return the ships to draw, in list order
     */
    public static List<Spacecraft> visibleShips(List<Spacecraft> ships, Body focus, Predicate<Spacecraft> transferring,
            Predicate<Spacecraft> onScreen) {
        if (ships == null || transferring == null || onScreen == null) {
            throw new IllegalArgumentException("Ships and predicates cannot be null");
        }
        boolean shipFocused = ship(focus) != null;
        List<Spacecraft> visible = new ArrayList<>();
        for (Spacecraft ship : ships) {
            if (ship == focus || transferring.test(ship) || (shipFocused && onScreen.test(ship))) {
                visible.add(ship);
            }
        }
        return visible;
    }

    /**
     * @return what comes after current in the list, wrapping round; the first one if current is not in it
     */
    public static <T> T next(List<? extends T> items, T current) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("List cannot be null or empty");
        }
        int index = items.indexOf(current);
        return items.get((index + 1) % items.size());
    }

    /**
     * @return everything the camera can focus on: ships first, then the planets and moons
     */
    public static List<Body> targets(Simulation simulation) {
        List<Body> targets = new ArrayList<>(simulation.getShips());
        targets.addAll(simulation.getCelestialBodies());
        return targets;
    }

    /**
     * The "/" search list: every ship, planet and moon, described.
     */
    public static List<Suggestion> searchSuggestions(Simulation simulation, String query) {
        if (simulation == null) {
            throw new IllegalArgumentException("Simulation cannot be null");
        }
        List<Suggestion> all = new ArrayList<>();
        for (Body body : targets(simulation)) {
            all.add(new Suggestion(body.getName(), describe(simulation, body)));
        }
        return Suggestion.filter(all, query);
    }

    /**
     * @return the target with this name, ignoring case and spaces at the ends, or null
     */
    public static Body find(Simulation simulation, String name) {
        if (simulation == null || name == null) {
            return null;
        }
        String wanted = name.trim();
        for (Body body : targets(simulation)) {
            if (body.getName().equalsIgnoreCase(wanted)) {
                return body;
            }
        }
        return null;
    }

    /**
     * @return a few words saying what the body is, such as "moon of Jupiter"
     */
    public static String describe(Simulation simulation, Body body) {
        if (body instanceof Spacecraft ship) {
            if (simulation.hasCrashed(ship)) {
                return "wrecked ship on " + simulation.getCrashedInto(ship).getName();
            }
            return "ship orbiting " + simulation.getReferenceBody(ship).getName();
        }
        CelestialBody celestial = (CelestialBody) body;
        CelestialBody parent = simulation.getParent(celestial);
        if (parent == null) {
            return "star";
        }
        if (simulation.getParent(parent) == null) {
            return "planet";
        }
        return "moon of " + parent.getName();
    }
}
