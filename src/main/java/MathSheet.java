import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * MathSheet class
 * The text of the math panel on the right of the window: the equations behind
 * what is on screen, with the real numbers put in. It shows, in order:
 *
 *   the autopilot's recent calculations, if the focused ship has one
 *   the transfer planned with T, if there is one
 *   the orbit of the focused ship, or the numbers of the focused planet or moon
 *
 * Each part is a Section: a title and lines of equations.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */

public final class MathSheet {

    /**
     * One block of the panel.
     */
    public record Section(String title, List<String> lines) {
        public Section {
            lines = List.copyOf(lines);
        }
    }

    private MathSheet() {
        // Prevent instantiation
    }

    /**
     * Everything for the panel.
     * @param focus what the camera follows
     * @param plan the T plan for the focused ship, or null
     * @param planError why the T query has no plan, or null
     * @param autopilot the focused ship's autopilot, or null
     */
    public static List<Section> build(Simulation simulation, Body focus, TransferPlanner.Plan plan, String planError,
            Autopilot autopilot) {
        if (simulation == null || focus == null) {
            throw new IllegalArgumentException("Simulation and focus cannot be null");
        }
        List<Section> sections = new ArrayList<>();
        if (autopilot != null) {
            List<String> lines = new ArrayList<>();
            lines.add(autopilot.getStatus());
            lines.addAll(autopilot.getMathLog());
            sections.add(new Section("Autopilot", lines));
        }
        if (plan != null) {
            sections.add(new Section("Transfer plan", plan.getMath()));
        } else if (planError != null) {
            sections.add(new Section("Transfer plan", List.of(planError)));
        }
        if (focus instanceof Spacecraft ship) {
            sections.add(new Section("Orbit of " + ship.getName(), shipOrbit(simulation, ship)));
        } else {
            sections.add(new Section(focus.getName(), body(simulation, (CelestialBody) focus)));
        }
        return sections;
    }

    /**
     * The ship's orbit from its position and velocity (vis-viva and the orbital elements).
     */
    public static List<String> shipOrbit(Simulation simulation, Spacecraft ship) {
        List<String> lines = new ArrayList<>();
        if (simulation.hasCrashed(ship)) {
            lines.add("Crashed into " + simulation.getCrashedInto(ship).getName());
            return lines;
        }
        CelestialBody reference = simulation.getReferenceBody(ship);
        String name = reference.getName();
        lines.add("Around " + name + " (the smallest sphere of influence the ship is in)");
        orbitLines(lines, ship, reference, "ship");
        if (simulation.getParent(reference) != null) {
            CelestialBody parent = simulation.getParent(reference);
            double distance = reference.getPosition().distanceTo(parent.getPosition());
            double ratio = reference.getMass() / parent.getMass();
            lines.add(String.format("r_SOI = d (m/M)^0.4 = %s km × (%s)^0.4 = %s km", km(distance), num(ratio),
                    km(simulation.sphereOfInfluenceRadius(reference))));
        }
        return lines;
    }

    /**
     * A planet's or moon's numbers: surface gravity, escape speed, its orbit and sphere of influence.
     */
    public static List<String> body(Simulation simulation, CelestialBody body) {
        List<String> lines = new ArrayList<>();
        double mu = Constants.GRAVITATIONAL_CONSTANT * body.getMass();
        double radius = body.getRadius();
        lines.add(String.format("μ = G M = %s × %s = %s m³/s²", num(Constants.GRAVITATIONAL_CONSTANT),
                num(body.getMass()), num(mu)));
        lines.add(String.format("g = μ / R² = %s / (%s m)² = %s m/s²", num(mu), num(radius), num(mu / (radius * radius))));
        lines.add(String.format("v_esc = √(2 μ / R) = %s m/s", num(Math.sqrt(2 * mu / radius))));
        CelestialBody parent = simulation.getParent(body);
        if (parent == null) {
            lines.add("Orbits nothing: the center of the system");
            return lines;
        }
        lines.add("Orbit around " + parent.getName() + ":");
        orbitLines(lines, body, parent, "body");
        double distance = body.getPosition().distanceTo(parent.getPosition());
        lines.add(String.format("r_SOI = d (m/M)^0.4 = %s km × (%s)^0.4 = %s km", km(distance),
                num(body.getMass() / parent.getMass()), km(simulation.sphereOfInfluenceRadius(body))));
        return lines;
    }

    private static void orbitLines(List<String> lines, Body body, CelestialBody central, String what) {
        OrbitalElements orbit = OrbitalElements.of(body, central);
        double mu = orbit.getMu();
        double r = orbit.getRadius();
        double v = orbit.getSpeed();
        double energy = orbit.getSpecificEnergy();
        double h = body.getPosition().subtract(central.getPosition())
                .cross(body.getVelocity().subtract(central.getVelocity())).magnitude();
        lines.add(String.format("μ = G M_%s = %s m³/s²", central.getName(), num(mu)));
        lines.add(String.format("r = |r_%s − r_%s| = %s km", what, central.getName(), km(r)));
        lines.add(String.format("v = |v_%s − v_%s| = %s m/s", what, central.getName(), num(v)));
        lines.add(String.format("ε = v²/2 − μ/r = %s − %s = %s J/kg", num(v * v / 2), num(mu / r), num(energy)));
        lines.add(String.format("h = |r × v| = %s m²/s", num(Math.abs(h))));
        lines.add(String.format("e = √(1 + 2 ε h² / μ²) = %s", num(orbit.getEccentricity())));
        if (!orbit.isBound()) {
            lines.add(String.format("a = -μ / (2 ε) = %s km (negative: escaping)", km(orbit.getSemiMajorAxis())));
            lines.add(String.format("v∞ = √(2 ε) = %s m/s", num(Math.sqrt(2 * energy))));
            return;
        }
        double a = orbit.getSemiMajorAxis();
        double surface = central.getRadius();
        lines.add(String.format("a = -μ / (2 ε) = %s km", km(a)));
        lines.add(String.format("r_p = a (1 − e) = %s km (%s km up)", km(orbit.getPeriapsis()), km(orbit.getPeriapsis() - surface)));
        lines.add(String.format("r_a = a (1 + e) = %s km (%s km up)", km(orbit.getApoapsis()), km(orbit.getApoapsis() - surface)));
        lines.add(String.format("T = 2 π √(a³ / μ) = %s", Format.duration(orbit.getPeriod())));
        lines.add(String.format("v_circ = √(μ / r) = %s m/s", num(Math.sqrt(mu / r))));
    }

    /**
     * A number written short: grouped digits for everyday sizes, otherwise like 3.986e14.
     */
    public static String num(double x) {
        if (Double.isNaN(x)) {
            return "NaN";
        }
        if (Double.isInfinite(x)) {
            return x > 0 ? "infinity" : "-infinity";
        }
        double size = Math.abs(x);
        if (size == 0) {
            return "0";
        }
        if (size >= 1e9 || size < 1e-3) {
            String s = String.format(Locale.ROOT, "%.3e", x);
            int e = s.indexOf('e');
            String mantissa = s.substring(0, e).replaceAll("0+$", "").replaceAll("\\.$", "");
            int exponent = Integer.parseInt(s.substring(e + 1));
            return mantissa + "e" + exponent;
        }
        if (size >= 1000) {
            return String.format(Locale.ROOT, "%,.0f", x);
        }
        if (size >= 1) {
            return String.format(Locale.ROOT, "%.4g", x).replaceAll("(\\.\\d*?)0+$", "$1").replaceAll("\\.$", "");
        }
        return String.format(Locale.ROOT, "%.4f", x).replaceAll("0+$", "");
    }

    /**
     * @return meters as kilometers, written short
     */
    public static String km(double meters) {
        return num(meters / 1000.0);
    }

    /**
     * Breaks a line into pieces at most width characters long, at spaces where it can;
     * the pieces after the first are indented.
     */
    public static List<String> wrap(String line, int width) {
        if (width < 8) {
            throw new IllegalArgumentException("Width must be at least 8");
        }
        List<String> pieces = new ArrayList<>();
        String rest = line;
        String indent = "";
        while (indent.length() + rest.length() > width) {
            int room = width - indent.length();
            int cut = rest.lastIndexOf(' ', room);
            if (cut <= 0) {
                cut = room;
            }
            pieces.add(indent + rest.substring(0, cut));
            rest = rest.substring(cut).stripLeading();
            indent = "    ";
        }
        pieces.add(indent + rest);
        return pieces;
    }
}
