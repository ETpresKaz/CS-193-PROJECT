import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/**
 * MathSheetTest class
 * Tests the text of the math panel.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */
public class MathSheetTest {

    private static boolean anyStartsWith(List<String> lines, String start) {
        return lines.stream().anyMatch(line -> line.startsWith(start));
    }

    @Test
    public void numTest() {
        assertEquals("3.986e14", MathSheet.num(3.986004e14));
        assertEquals("6.674e-11", MathSheet.num(6.6743e-11));
        assertEquals("7,669", MathSheet.num(7668.6));
        assertEquals("9.807", MathSheet.num(9.8066));
        assertEquals("12", MathSheet.num(12.0));
        assertEquals("0.0012", MathSheet.num(0.0012));
        assertEquals("-29,400,000", MathSheet.num(-2.94e7));
        assertEquals("1.266e-16", MathSheet.num(1.2656e-16));
        assertEquals("0", MathSheet.num(0));
        assertEquals("infinity", MathSheet.num(Double.POSITIVE_INFINITY));
        assertEquals("6,771", MathSheet.km(6_771_000));
    }

    @Test
    public void wrapTest() {
        assertEquals(List.of("short"), MathSheet.wrap("short", 20));
        List<String> pieces = MathSheet.wrap("one two three four five six seven", 12);
        assertEquals("one two", pieces.get(0));
        for (String piece : pieces) {
            assertTrue(piece.length() <= 12, piece);
        }
        // later pieces are indented, and nothing is lost
        assertTrue(pieces.get(1).startsWith("    "));
        assertEquals("one two three four five six seven",
                String.join(" ", pieces.stream().map(String::strip).toList()));
        // a word longer than the line is cut
        assertTrue(MathSheet.wrap("abcdefghijklmnopqrstuvwxyz", 10).size() >= 3);
        assertThrows(IllegalArgumentException.class, () -> MathSheet.wrap("x", 3));
    }

    @Test
    public void shipOrbitTest() {
        Simulation simulation = Scenarios.solarSystem(1.0);
        Spacecraft ship = Scenarios.launchShip(simulation, 1);
        List<MathSheet.Section> sections = MathSheet.build(simulation, ship, null, null, null);
        assertEquals(1, sections.size());
        assertEquals("Orbit of S1", sections.get(0).title());
        List<String> lines = sections.get(0).lines();
        assertEquals("Around Earth (the smallest sphere of influence the ship is in)", lines.get(0));
        assertTrue(lines.contains("μ = G M_Earth = 3.986e14 m³/s²"), lines.toString());
        assertTrue(anyStartsWith(lines, "a = -μ / (2 ε) = 6,771 km"), lines.toString());
        assertTrue(anyStartsWith(lines, "T = 2 π √(a³ / μ) = "));
        assertTrue(anyStartsWith(lines, "r_SOI = d (m/M)^0.4"));
    }

    @Test
    public void bodyTest() {
        Simulation simulation = Scenarios.solarSystem(1.0);
        List<String> earth = MathSheet.body(simulation, simulation.getBody("Earth"));
        assertTrue(anyStartsWith(earth, "g = μ / R² = "));
        assertTrue(earth.stream().anyMatch(line -> line.startsWith("g = ") && line.endsWith("= 9.82 m/s²")), earth.toString());
        assertTrue(anyStartsWith(earth, "v_esc = √(2 μ / R) = 11,18"));
        assertTrue(earth.contains("Orbit around Sun:"));
        List<String> sun = MathSheet.body(simulation, simulation.getCentralBody());
        assertEquals("Orbits nothing: the center of the system", sun.get(sun.size() - 1));
    }

    @Test
    public void everyPlanHasItsMathTest() {
        Simulation simulation = Scenarios.solarSystem(1.0);
        Spacecraft ship = Scenarios.launchShip(simulation, 1);
        TransferPlanner.Plan altitude = TransferPlanner.plan(simulation, ship, "35786");
        assertTrue(anyStartsWith(altitude.getMath(), "a = (r₁ + r₂) / 2 = 24,"), altitude.getMath().toString());
        assertTrue(anyStartsWith(altitude.getMath(), "t = π √(a³ / μ) = "));
        assertTrue(anyStartsWith(TransferPlanner.plan(simulation, ship, "Moon").getMath(), "lead needed θ = π − ω t"));
        assertTrue(anyStartsWith(TransferPlanner.plan(simulation, ship, "Mars").getMath(), "escape Δv = √(v∞² + 2μ/r) − v"));
        Simulation lunar = Scenarios.lunarOrbit(1.0);
        assertTrue(anyStartsWith(TransferPlanner.plan(lunar, lunar.getShip(), "Earth").getMath(), "v∞ = |v_Moon − v|"));

        // the plan goes in the panel above the orbit, and an error shows in its place
        List<MathSheet.Section> withPlan = MathSheet.build(simulation, ship, altitude, null, null);
        assertEquals(List.of("Transfer plan", "Orbit of S1"), withPlan.stream().map(MathSheet.Section::title).toList());
        List<MathSheet.Section> withError = MathSheet.build(simulation, ship, null, "Nothing called \"Xyz\"", null);
        assertEquals(List.of("Nothing called \"Xyz\""), withError.get(0).lines());
    }

    @Test
    public void autopilotLogsItsCalculationsTest() {
        Simulation simulation = Scenarios.lowOrbit(1.0);
        simulation.start();
        Autopilot autopilot = Autopilot.fly(TransferPlanner.plan(simulation, simulation.getShip(), "2000"), simulation,
                simulation.getShip());
        for (int i = 0; i < 500_000 && autopilot.isActive(); i++) {
            autopilot.beforeStep();
            simulation.setTimeStep(Math.min(1.0, autopilot.getMaxTimeStep()));
            simulation.update();
        }
        List<String> log = autopilot.getMathLog();
        // newest first: arrived, the circularization, the transfer burn
        assertTrue(log.get(0).endsWith("Arrived"), log.toString());
        assertTrue(log.stream().anyMatch(line -> line.endsWith("Circularizing at apoapsis")));
        assertTrue(log.stream().anyMatch(line -> line.endsWith("Transfer burn")));
        assertTrue(log.stream().anyMatch(line -> line.startsWith("  Δv₁ = √(μ (2/r₁ − 1/a)) − v = ")));
        List<MathSheet.Section> sections = MathSheet.build(simulation, simulation.getShip(), null, null, autopilot);
        assertEquals("Autopilot", sections.get(0).title());
        assertEquals(autopilot.getStatus(), sections.get(0).lines().get(0));
    }

    @Test
    public void correctionsAreLoggedTest() {
        Simulation simulation = Scenarios.earthMoon(1.0);
        simulation.start();
        Autopilot autopilot = Autopilot.start(Autopilot.Mission.TO_MOON, simulation);
        for (int i = 0; i < 3_000_000 && autopilot.getCorrectionsDone() == 0; i++) {
            autopilot.beforeStep();
            simulation.setTimeStep(Math.min(1.0, autopilot.getMaxTimeStep()));
            simulation.update();
        }
        List<String> log = autopilot.getMathLog();
        assertTrue(log.get(0).contains("Course correction 1 (predicted with full gravity)"), log.toString());
        assertTrue(log.stream().anyMatch(line -> line.contains("predicted paths: burn")));
        assertTrue(log.stream().anyMatch(line -> line.endsWith("Launch window reached")));
    }
}
