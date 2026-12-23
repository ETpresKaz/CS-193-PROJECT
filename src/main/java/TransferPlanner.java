import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * TransferPlanner class
 * Works out a Hohmann transfer for a ship from whatever is typed into the
 * transfer search bar (T). The ship orbits a body B, and the query can be:
 *
 *   an altitude ("35786 km", "500", "2000000 m")  orbit-to-orbit around B (HohmannTransfer)
 *   a moon of B                                    B to the moon (LunarTransfer)
 *   B's parent                                     back down from B (e.g. Moon to Earth)
 *   a body that orbits B's parent                  B to it around their parent (e.g. Earth to Mars)
 *
 * The last two use patched conics. The transfer runs around the parent P
 * between r1 and r2, with a = (r1 + r2) / 2, so at each end the ship has
 * a speed left over against B or the target, v_inf = |v_body - v_transfer|.
 * Leaving or arriving from a circular orbit at radius r around a body
 * with gravitational parameter mu costs
 *
 *   dv = sqrt(v_inf^2 + 2 mu / r) - sqrt(mu / r)        (the Oberth effect)
 *
 * Between two bodies orbiting the same parent (two planets, or two moons) the
 * launch window, the leftover speeds and the trip time come from
 * InterplanetaryTransfer, which uses their real elliptical orbits.
 *
 * Distances and speeds are the bodies' current ones, so the plan changes a
 * little as they move along their (slightly elliptical) orbits.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */

public final class TransferPlanner {
    public enum Kind { ALTITUDE, TO_MOON, TO_PARENT, TO_SIBLING }

    /**
     * One line of the plan, highlighted when it says to burn now.
     */
    public record Line(String text, boolean highlight) { }

    private static final double TWO_PI = 2 * Math.PI;
    private static final Pattern ALTITUDE = Pattern.compile("^([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*(km|m)?$");
    // below this many seconds to the window, the plan says to burn now
    private static final double WINDOW_NOW = 600;

    private TransferPlanner() {
        // Prevent instantiation
    }

    /**
     * A worked-out transfer.
     */
    public static final class Plan {
        private final Kind kind;
        private final CelestialBody from;
        private final CelestialBody target;
        private final double departureDeltaV;
        private final double arrivalDeltaV;
        private final double transferTime;
        private final double timeToWindow;
        private final double targetAltitude;
        private final List<Line> lines;
        private final List<String> math;

        private Plan(Kind kind, CelestialBody from, CelestialBody target, double departureDeltaV, double arrivalDeltaV,
                double transferTime, double timeToWindow, double targetAltitude, List<Line> lines, List<String> math) {
            this.kind = kind;
            this.from = from;
            this.target = target;
            this.departureDeltaV = departureDeltaV;
            this.arrivalDeltaV = arrivalDeltaV;
            this.transferTime = transferTime;
            this.timeToWindow = timeToWindow;
            this.targetAltitude = targetAltitude;
            this.lines = Collections.unmodifiableList(lines);
            this.math = List.copyOf(math);
        }

        public Kind getKind() {
            return kind;
        }

        /**
         * @return the body the ship is orbiting now
         */
        public CelestialBody getFrom() {
            return from;
        }

        /**
         * @return the body being flown to, or null for an altitude change
         */
        public CelestialBody getTarget() {
            return target;
        }

        /**
         * @return the first burn, signed for an altitude change (prograde positive), otherwise its size
         */
        public double getDepartureDeltaV() {
            return departureDeltaV;
        }

        /**
         * @return the burn at the far end to end in a circular orbit, signed like the departure burn
         */
        public double getArrivalDeltaV() {
            return arrivalDeltaV;
        }

        public double getTotalDeltaV() {
            return Math.abs(departureDeltaV) + Math.abs(arrivalDeltaV);
        }

        /**
         * @return seconds of coasting between the two burns
         */
        public double getTransferTime() {
            return transferTime;
        }

        /**
         * @return seconds until the departure burn should start: 0 for now, infinity for never
         */
        public double getTimeToWindow() {
            return timeToWindow;
        }

        /**
         * @return the altitude (meters above the surface) of the orbit the transfer ends in
         */
        public double getTargetAltitude() {
            return targetAltitude;
        }

        public List<Line> getLines() {
            return lines;
        }

        /**
         * @return the equations behind the plan with the numbers put in, for the math panel
         */
        public List<String> getMath() {
            return math;
        }
    }

    /**
     * Orbit to end in around a body when arriving: 5% of its radius up, at least
     * 100 km, but no more than a fifth of its radius for small moons (100 km at the
     * Moon, about 320 km at Earth, about 3,500 km at Jupiter, 50 km at Enceladus).
     */
    public static double captureAltitude(CelestialBody body) {
        return Math.max(0.05 * body.getRadius(), Math.min(100_000, 0.2 * body.getRadius()));
    }

    /**
     * @param query what was typed: an altitude or a body name
     * @throws IllegalArgumentException with a message to show if no plan can be made
     */
    public static Plan plan(Simulation simulation, Spacecraft ship, String query) {
        if (simulation == null || ship == null) {
            throw new IllegalArgumentException("Simulation and ship cannot be null");
        }
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("Type a body or an altitude");
        }
        if (simulation.hasCrashed(ship)) {
            throw new IllegalArgumentException(ship.getName() + " has crashed");
        }
        CelestialBody from = simulation.getReferenceBody(ship);
        OrbitalElements orbit = OrbitalElements.of(ship, from);
        if (!orbit.isBound()) {
            throw new IllegalArgumentException(ship.getName() + " is not in a closed orbit around " + from.getName());
        }
        Double altitude = parseAltitude(query);
        if (altitude != null) {
            return altitudePlan(simulation, ship, from, orbit, altitude);
        }
        CelestialBody target = findBody(simulation, query);
        CelestialBody parent = simulation.getParent(from);
        if (target == from) {
            throw new IllegalArgumentException("Already orbiting " + from.getName()
                    + ". Type an altitude (like 500 km) or another body");
        }
        if (simulation.getParent(target) == from) {
            return moonPlan(ship, from, target);
        }
        if (target == parent) {
            return parentPlan(ship, from, parent, orbit);
        }
        if (parent != null && simulation.getParent(target) == parent) {
            return siblingPlan(simulation, from, target, parent, orbit);
        }
        throw new IllegalArgumentException("No direct transfer from " + from.getName() + " to " + target.getName()
                + ". Try a moon of " + from.getName()
                + (parent == null ? "" : ", " + parent.getName() + " or a body orbiting it"));
    }

    /**
     * The T search list: an altitude if the query is a number, otherwise every
     * body the ship can plan a transfer to from where it is.
     */
    public static List<Suggestion> suggestions(Simulation simulation, Spacecraft ship, String query) {
        if (simulation == null || ship == null) {
            throw new IllegalArgumentException("Simulation and ship cannot be null");
        }
        CelestialBody from = simulation.getReferenceBody(ship);
        Double altitude = query == null ? null : parseAltitude(query);
        if (altitude != null) {
            return List.of(new Suggestion(query.trim(), "altitude above " + from.getName()));
        }
        List<Suggestion> all = new ArrayList<>();
        for (CelestialBody moon : simulation.getChildren(from)) {
            all.add(new Suggestion(moon.getName(), "moon of " + from.getName()));
        }
        CelestialBody parent = simulation.getParent(from);
        if (parent != null) {
            all.add(new Suggestion(parent.getName(), "back down from " + from.getName()));
            for (CelestialBody sibling : simulation.getChildren(parent)) {
                if (sibling != from) {
                    all.add(new Suggestion(sibling.getName(), "orbits " + parent.getName() + " like " + from.getName()));
                }
            }
        }
        return Suggestion.filter(all, query);
    }

    /**
     * @return the altitude in meters if the query is a number (km unless it ends in m), otherwise null
     */
    static Double parseAltitude(String query) {
        Matcher matcher = ALTITUDE.matcher(query.trim().toLowerCase(Locale.ROOT));
        if (!matcher.matches()) {
            return null;
        }
        double value = Double.parseDouble(matcher.group(1).replace(",", ""));
        return "m".equals(matcher.group(2)) ? value : value * 1000.0;
    }

    /**
     * Exact name first (ignoring case), then a name that starts with the query if only one does.
     */
    private static CelestialBody findBody(Simulation simulation, String query) {
        String wanted = query.trim().toLowerCase(Locale.ROOT);
        List<CelestialBody> starts = new ArrayList<>();
        for (CelestialBody body : simulation.getCelestialBodies()) {
            String name = body.getName().toLowerCase(Locale.ROOT);
            if (name.equals(wanted)) {
                return body;
            }
            if (name.startsWith(wanted)) {
                starts.add(body);
            }
        }
        if (starts.size() == 1) {
            return starts.get(0);
        }
        if (starts.isEmpty()) {
            throw new IllegalArgumentException("Nothing called \"" + query.trim() + "\"");
        }
        throw new IllegalArgumentException("\"" + query.trim() + "\" could be " + starts.get(0).getName()
                + " or " + starts.get(1).getName());
    }

    // ---------- the four kinds of plan ----------

    private static Plan altitudePlan(Simulation simulation, Spacecraft ship, CelestialBody from, OrbitalElements orbit,
            double altitude) {
        if (altitude <= 0) {
            throw new IllegalArgumentException("Altitude must be above the surface");
        }
        double sphere = simulation.sphereOfInfluenceRadius(from);
        if (from.getRadius() + altitude >= sphere) {
            throw new IllegalArgumentException(String.format("That is outside %s's sphere of influence (%,.0f km up)",
                    from.getName(), (sphere - from.getRadius()) / 1000));
        }
        HohmannTransfer transfer = HohmannTransfer.fromCurrentOrbit(ship, from, from.getRadius() + altitude);
        double burn1 = transfer.departureDeltaVFrom(orbit.getSpeed());
        double burn2 = transfer.getArrivalDeltaV();
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(String.format("Transfer to %,.0f km above %s", altitude / 1000, from.getName()), false));
        lines.add(new Line("Burn 1:    " + burn(burn1) + " now", true));
        lines.add(new Line("Coast:     " + Format.duration(transfer.getTransferTime()), false));
        lines.add(new Line("Burn 2:    " + burn(burn2) + " on arrival", false));
        lines.add(new Line(String.format("Total:     %,.1f m/s", Math.abs(burn1) + Math.abs(burn2)), false));
        if (orbit.getEccentricity() > 0.01) {
            lines.add(new Line(String.format("Most accurate at periapsis/apoapsis (e = %.3f)", orbit.getEccentricity()), false));
        }
        double mu = orbit.getMu();
        double r1 = transfer.getStartRadius();
        double r2 = transfer.getTargetRadius();
        double a = transfer.getTransferSemiMajorAxis();
        double vt1 = Math.sqrt(mu * (2 / r1 - 1 / a));
        double vt2 = Math.sqrt(mu * (2 / r2 - 1 / a));
        List<String> math = new ArrayList<>();
        math.add("Hohmann transfer around " + from.getName() + ": half an ellipse touching both orbits");
        math.add(String.format("μ = G M = %s m³/s²", MathSheet.num(mu)));
        math.add(String.format("r₁ = %s km (now),  r₂ = R + %s km = %s km", MathSheet.km(r1), MathSheet.km(altitude), MathSheet.km(r2)));
        math.add(String.format("a = (r₁ + r₂) / 2 = %s km", MathSheet.km(a)));
        math.add(String.format("v at r₁ on the ellipse = √(μ (2/r₁ − 1/a)) = %s m/s", MathSheet.num(vt1)));
        math.add(String.format("Δv₁ = %s − %s (now) = %s m/s", MathSheet.num(vt1), MathSheet.num(orbit.getSpeed()), MathSheet.num(burn1)));
        math.add(String.format("v at r₂ on the ellipse = √(μ (2/r₂ − 1/a)) = %s m/s", MathSheet.num(vt2)));
        math.add(String.format("v_circ at r₂ = √(μ / r₂) = %s m/s", MathSheet.num(Math.sqrt(mu / r2))));
        math.add(String.format("Δv₂ = %s − %s = %s m/s", MathSheet.num(Math.sqrt(mu / r2)), MathSheet.num(vt2), MathSheet.num(burn2)));
        math.add(String.format("t = π √(a³ / μ) = %s", Format.duration(transfer.getTransferTime())));
        return new Plan(Kind.ALTITUDE, from, null, burn1, burn2, transfer.getTransferTime(), 0, altitude, lines, math);
    }

    private static Plan moonPlan(Spacecraft ship, CelestialBody from, CelestialBody moon) {
        double captureAltitude = captureAltitude(moon);
        LunarTransfer plan = LunarTransfer.plan(ship, from, moon, captureAltitude);
        double startIn = plan.getTimeToBurnStart();
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(from.getName() + " to " + moon.getName(), false));
        lines.add(new Line(String.format("%s lead: %.1f deg now, %.1f needed", moon.getName(),
                Math.toDegrees(plan.getCurrentPhase()), Math.toDegrees(plan.getRequiredPhase())), false));
        lines.add(windowLine(startIn));
        lines.add(new Line(String.format("Burn 1:    %s (%.0f s)", burn(plan.getDepartureDeltaV()),
                Spacecraft.burnDuration(plan.getDepartureDeltaV())), false));
        lines.add(new Line(String.format("Cut engine at apoapsis %,.0f km", (plan.getTargetApoapsis() - from.getRadius()) / 1000), false));
        lines.add(new Line("Coast:     " + Format.duration(plan.getTransferTime()), false));
        lines.add(new Line(String.format("Capture:   %,.1f m/s retrograde at %,.0f km", plan.getCaptureDeltaV(),
                captureAltitude / 1000), false));
        lines.add(new Line(String.format("Total:     %,.1f m/s", Math.abs(plan.getDepartureDeltaV()) + plan.getCaptureDeltaV()), false));
        double mu = mu(from);
        Vector3D moonR = moon.getPosition().subtract(from.getPosition());
        Vector3D moonV = moon.getVelocity().subtract(from.getVelocity());
        double moonRate = moonR.cross(moonV).magnitude() / moonR.magnitudeSquared();
        HohmannTransfer transfer = plan.getTransfer();
        double r1 = transfer.getStartRadius();
        double r2 = plan.getTargetApoapsis();
        double a = transfer.getTransferSemiMajorAxis();
        double rc = plan.getCaptureRadius();
        double vInf = plan.getArrivalSpeed();
        List<String> math = new ArrayList<>();
        math.add(from.getName() + " to " + moon.getName() + " (patched conics)");
        math.add(String.format("μ_%s = %s,  μ_%s = %s m³/s²", from.getName(), MathSheet.num(mu), moon.getName(), MathSheet.num(mu(moon))));
        math.add(String.format("r₁ = %s km,  aim r₂ = d − %s km = %s km", MathSheet.km(r1), MathSheet.km(plan.getAimOffset()), MathSheet.km(r2)));
        math.add(String.format("a = (r₁ + r₂) / 2 = %s km", MathSheet.km(a)));
        math.add(String.format("Δv₁ = √(μ (2/r₁ − 1/a)) − v = %s m/s", MathSheet.num(plan.getDepartureDeltaV())));
        math.add(String.format("t = π √(a³ / μ) = %s", Format.duration(plan.getTransferTime())));
        math.add(String.format("ω_%s = |r × v| / r² = %s rad/s", moon.getName(), MathSheet.num(moonRate)));
        math.add(String.format("lead needed θ = π − ω t = 180° − %.1f° = %.1f°", Math.toDegrees(moonRate * plan.getTransferTime()),
                Math.toDegrees(plan.getRequiredPhase())));
        math.add(String.format("lead now φ = %.1f°,  window in %s", Math.toDegrees(plan.getCurrentPhase()), Format.duration(Math.max(0, startIn))));
        math.add(String.format("v∞ at %s = %s m/s", moon.getName(), MathSheet.num(vInf)));
        math.add(String.format("capture Δv = √(v∞² + 2μ/r) − √(μ/r), r = %s km", MathSheet.km(rc)));
        math.add(String.format("           = %s − %s = %s m/s", MathSheet.num(Math.sqrt(vInf * vInf + 2 * mu(moon) / rc)),
                MathSheet.num(Math.sqrt(mu(moon) / rc)), MathSheet.num(plan.getCaptureDeltaV())));
        return new Plan(Kind.TO_MOON, from, moon, plan.getDepartureDeltaV(), -plan.getCaptureDeltaV(),
                plan.getTransferTime(), Math.max(0, startIn), captureAltitude, lines, math);
    }

    /**
     * Down from body B to a low orbit around its parent P: the transfer's high
     * point is B's distance, so the ship escapes B slower than B moves.
     */
    private static Plan parentPlan(Spacecraft ship, CelestialBody from, CelestialBody parent, OrbitalElements orbit) {
        double muParent = mu(parent);
        double distance = from.getPosition().distanceTo(parent.getPosition());
        double fromSpeed = from.getVelocity().subtract(parent.getVelocity()).magnitude();
        double captureAltitude = captureAltitude(parent);
        double low = parent.getRadius() + captureAltitude;
        double a = (distance + low) / 2;
        double highSpeed = Math.sqrt(muParent * (2 / distance - 1 / a));
        double vInfinity = Math.abs(fromSpeed - highSpeed);
        double departure = escapeBurn(vInfinity, mu(from), orbit);
        double lowSpeed = Math.sqrt(muParent * (2 / low - 1 / a));
        double capture = lowSpeed - Math.sqrt(muParent / low);
        double time = Math.PI * Math.sqrt(a * a * a / muParent);
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(from.getName() + " back to " + parent.getName(), false));
        lines.add(new Line(String.format("Escape:    %,.1f m/s prograde, leave at %,.0f m/s", departure, vInfinity), false));
        lines.add(new Line("           backwards along " + from.getName() + "'s path", false));
        lines.add(new Line("Coast:     " + Format.duration(time), false));
        lines.add(new Line(String.format("Capture:   %,.1f m/s retrograde at %,.0f km", capture, captureAltitude / 1000), false));
        lines.add(new Line(String.format("Total:     %,.1f m/s", departure + capture), false));
        List<String> math = new ArrayList<>();
        math.add(from.getName() + " back down to " + parent.getName() + " (patched conics)");
        math.add(String.format("transfer from d = %s km down to r = %s km", MathSheet.km(distance), MathSheet.km(low)));
        math.add(String.format("a = (d + r) / 2 = %s km", MathSheet.km(a)));
        math.add(String.format("v at d = √(μ_%s (2/d − 1/a)) = %s m/s", parent.getName(), MathSheet.num(highSpeed)));
        math.add(String.format("v∞ = |v_%s − v| = |%s − %s| = %s m/s", from.getName(), MathSheet.num(fromSpeed), MathSheet.num(highSpeed),
                MathSheet.num(vInfinity)));
        math.add(String.format("escape Δv = √(v∞² + 2μ_%s/r) − v_now = %s m/s", from.getName(), MathSheet.num(departure)));
        math.add(String.format("capture Δv = √(μ (2/r − 1/a)) − √(μ/r) = %s − %s = %s m/s", MathSheet.num(lowSpeed),
                MathSheet.num(Math.sqrt(muParent / low)), MathSheet.num(capture)));
        math.add(String.format("t = π √(a³ / μ) = %s", Format.duration(time)));
        return new Plan(Kind.TO_PARENT, from, parent, departure, -capture, time, 0, captureAltitude, lines, math);
    }

    /**
     * From body B to another body that orbits the same parent (planet to planet,
     * moon to moon), on their real orbits.
     */
    private static Plan siblingPlan(Simulation simulation, CelestialBody from, CelestialBody target, CelestialBody sun,
            OrbitalElements orbit) {
        InterplanetaryTransfer.Window window = InterplanetaryTransfer.findWindow(simulation, from, target);
        if (window == null) {
            throw new IllegalArgumentException("No launch window from " + from.getName() + " to " + target.getName()
                    + " in the next 250 years");
        }
        double departure = escapeBurn(window.vInfinityOut(), mu(from), orbit);
        double captureAltitude = captureAltitude(target);
        double rp = target.getRadius() + captureAltitude;
        double vIn = window.vInfinityIn();
        double capture = Math.sqrt(vIn * vIn + 2 * mu(target) / rp) - Math.sqrt(mu(target) / rp);
        double startIn = window.departureTime() - simulation.getSimulationTime();
        if (startIn <= WINDOW_NOW) {
            startIn = 0;
        }
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(String.format("%s to %s (around %s)", from.getName(), target.getName(), sun.getName()), false));
        lines.add(new Line(String.format("%s lead: %.1f deg now, %.1f needed", target.getName(),
                Math.toDegrees(window.currentPhase()), Math.toDegrees(window.requiredPhase())), false));
        lines.add(windowLine(startIn));
        lines.add(new Line(String.format("Escape:    %,.1f m/s prograde, leave at %,.0f m/s", departure,
                window.vInfinityOut()), false));
        lines.add(new Line("           " + (window.outward() ? "forwards" : "backwards") + " along " + from.getName()
                + "'s path", false));
        lines.add(new Line("Coast:     " + Format.duration(window.transferTime()), false));
        lines.add(new Line(String.format("Capture:   %,.1f m/s retrograde at %,.0f km", capture, captureAltitude / 1000), false));
        lines.add(new Line(String.format("Total:     %,.1f m/s", departure + capture), false));
        lines.add(new Line("Windows every " + Format.duration(window.synodicPeriod()), false));
        double r = orbit.getRadius();
        List<String> math = new ArrayList<>();
        math.add(String.format("%s to %s around %s, on their real orbits", from.getName(), target.getName(), sun.getName()));
        math.add("For each departure day: leave along " + from.getName() + "'s path, with the speed that puts the");
        math.add("transfer's " + (window.outward() ? "aphelion a(1 + e)" : "perihelion a(1 − e)") + " at " + target.getName()
                + "'s distance on arrival");
        math.add("e = ((v² − μ/r) r − (r·v) v) / μ,  a = −μ / (2 (v²/2 − μ/r))");
        math.add("arrival time from Kepler: M = E − e sin E");
        math.add(String.format("window: %s leads by %.1f° (now %.1f°), in %s", target.getName(), Math.toDegrees(window.requiredPhase()),
                Math.toDegrees(window.currentPhase()), Format.duration(startIn)));
        math.add(String.format("t = %s", Format.duration(window.transferTime())));
        math.add(String.format("v∞ out = |v_ship − v_%s| = %s m/s (%s)", from.getName(), MathSheet.num(window.vInfinityOut()),
                window.outward() ? "forwards" : "backwards"));
        math.add(String.format("escape Δv = √(v∞² + 2μ/r) − v = √(%s² + 2 × %s / %s) − %s", MathSheet.num(window.vInfinityOut()),
                MathSheet.num(mu(from)), MathSheet.num(r), MathSheet.num(orbit.getSpeed())));
        math.add(String.format("           = %s m/s", MathSheet.num(departure)));
        math.add(String.format("v∞ in = %s m/s", MathSheet.num(vIn)));
        math.add(String.format("capture Δv = √(v∞² + 2μ/r) − √(μ/r), r = %s km", MathSheet.km(rp)));
        math.add(String.format("           = %s m/s", MathSheet.num(capture)));
        math.add(String.format("windows every 2π / |ω₂ − ω₁| = %s", Format.duration(window.synodicPeriod())));
        return new Plan(Kind.TO_SIBLING, from, target, departure, -capture, window.transferTime(), startIn,
                captureAltitude, lines, math);
    }

    /**
     * Burn from the ship's current orbit around a body to leave it with v_inf left over.
     */
    private static double escapeBurn(double vInfinity, double mu, OrbitalElements orbit) {
        double r = orbit.getRadius();
        return Math.sqrt(vInfinity * vInfinity + 2 * mu / r) - orbit.getSpeed();
    }

    private static Line windowLine(double seconds) {
        if (Double.isInfinite(seconds)) {
            return new Line("Window:    never (no closing angle)", false);
        }
        if (seconds <= 0) {
            return new Line("BURN NOW", true);
        }
        return new Line("Window in: " + Format.duration(seconds), false);
    }

    private static double mu(Body body) {
        return Constants.GRAVITATIONAL_CONSTANT * body.getMass();
    }

    private static double normalize(double angle) {
        double result = angle % TWO_PI;
        return result < 0 ? result + TWO_PI : result;
    }

    private static String burn(double deltaV) {
        return String.format("%,.1f m/s %s", Math.abs(deltaV), deltaV >= 0 ? "prograde" : "retrograde");
    }
}
