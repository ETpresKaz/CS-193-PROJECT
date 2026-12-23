/**
 * AltitudeAutopilot class
 * Changes a ship's orbit to a circular one at a new altitude around the same
 * body, the Hohmann way: burn now, coast half an orbit, then burn again to
 * circularize at the far side.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */

final class AltitudeAutopilot extends Autopilot {
    // true when climbing to a higher orbit
    private final boolean raising;

    AltitudeAutopilot(Simulation simulation, Spacecraft ship, CelestialBody around, double altitude) {
        super(Mission.CHANGE_ALTITUDE, simulation, ship, around, around.getRadius() + altitude, 1.0, MAX_TRIP_TIME);
        this.raising = targetRadius > ship.getPosition().distanceTo(around.getPosition());
    }

    /**
     * @return null if the ship can change altitude around this body now, otherwise why not
     */
    static String whyCannotFly(Simulation simulation, Spacecraft ship, CelestialBody around) {
        if (simulation.hasCrashed(ship)) {
            return "The ship has crashed";
        }
        if (simulation.getReferenceBody(ship) != around) {
            return "Must be orbiting " + around.getName();
        }
        if (!OrbitalElements.of(ship, around).isBound()) {
            return "Must be in orbit around " + around.getName();
        }
        return null;
    }

    /**
     * Burn 1: prograde to climb, retrograde to drop. Like the Moon departure, it
     * burns until the far side of the orbit reaches the target, which is more
     * accurate for a long burn than burning a fixed delta-v.
     */
    @Override
    protected void waitToDepart() {
        OrbitalElements orbit = OrbitalElements.of(ship, destination);
        HohmannTransfer transfer = new HohmannTransfer(orbit.getMu(), orbit.getRadius(), targetRadius);
        double deltaV = transfer.departureDeltaVFrom(orbit.getSpeed());
        burnCap = Math.abs(deltaV) * 1.2 + 1;
        beginBurn(Phase.DEPARTURE_BURN, raising ? BurnMode.PROGRADE : BurnMode.RETROGRADE);
        logMath("Transfer burn",
                String.format("a = (r₁ + r₂) / 2 = (%s + %s) / 2 = %s km", MathSheet.km(orbit.getRadius()),
                        MathSheet.km(targetRadius), MathSheet.km(transfer.getTransferSemiMajorAxis())),
                String.format("Δv₁ = √(μ (2/r₁ − 1/a)) − v = %s m/s", MathSheet.num(deltaV)),
                String.format("burn %s until the %s reaches %s km", raising ? "prograde" : "retrograde",
                        raising ? "apoapsis" : "periapsis", MathSheet.km(targetRadius)));
        continueDeparture();
    }

    @Override
    protected void continueDeparture() {
        OrbitalElements orbit = OrbitalElements.of(ship, destination);
        boolean reached = raising
                ? !orbit.isBound() || orbit.getApoapsis() >= targetRadius
                : orbit.getPeriapsis() <= targetRadius;
        remainingSimTime = Spacecraft.burnDuration(Math.max(0, burnCap / 1.2 - ship.getBurnDeltaV()));
        status = label() + String.format("transfer burn, %,.0f m/s", ship.getBurnDeltaV());
        if (reached || ship.getBurnDeltaV() >= burnCap) {
            endBurn();
            startCoast();
        }
    }

    /**
     * Burn 2: at apoapsis when climbing, at periapsis when dropping.
     */
    @Override
    protected void coast() {
        coastToApsis(raising);
    }

    @Override
    protected String label() {
        return String.format("To %,.0f km: ", (targetRadius - destination.getRadius()) / 1000);
    }
}
