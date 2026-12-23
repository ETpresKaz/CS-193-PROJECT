/**
 * LunarTransfer class
 * Plans a Hohmann-style transfer from an orbit around a planet out to its moon,
 * using patched conics: only the planet's gravity on the way out, then only the
 * moon's gravity once the ship arrives.
 *
 *   moon's angular rate      w_moon = (r x v) / r^2           (relative to the planet)
 *   phase needed at burn 1   theta  = pi - w_moon * t_transfer (moon ahead of ship)
 *   time until the window    t_wait = (phase_now - theta) / (w_ship - w_moon)
 *   arrival speed vs moon    v_inf  = |v_moon - v_transfer(apoapsis)|
 *   aim offset               b      = r_p * sqrt(1 + 2 mu_moon / (r_p v_inf^2))
 *   capture burn             dv     = sqrt(v_inf^2 + 2 mu_moon / r_p) - sqrt(mu_moon / r_p)
 *
 * The transfer's apoapsis is aimed b inside the moon's orbit (on the planet side)
 * rather than at the moon's center, so the ship swings past the moon at the
 * chosen periapsis and ends up orbiting it in the same direction as the planet.
 * Angles are measured in the plane of the ship's orbit, in its direction of
 * travel; a moon whose orbit is tilted from it is measured where it sits when
 * laid flat onto that plane, and the course corrections take care of the tilt.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */

public final class LunarTransfer {
    private static final double TWO_PI = 2 * Math.PI;
    private final HohmannTransfer transfer;
    private final double departureDeltaV;
    private final double currentPhase;
    private final double requiredPhase;
    private final double timeToWindow;
    private final double synodicPeriod;
    private final double arrivalSpeed;
    private final double aimOffset;
    private final double captureRadius;
    private final double captureDeltaV;

    private LunarTransfer(Body ship, CelestialBody planet, CelestialBody moon, double captureAltitude) {
        Vector3D shipR = ship.getPosition().subtract(planet.getPosition());
        Vector3D shipV = ship.getVelocity().subtract(planet.getVelocity());
        Vector3D moonR = moon.getPosition().subtract(planet.getPosition());
        Vector3D moonV = moon.getVelocity().subtract(planet.getVelocity());
        double mu = Constants.GRAVITATIONAL_CONSTANT * planet.getMass();
        double moonMu = Constants.GRAVITATIONAL_CONSTANT * moon.getMass();
        double moonDistance = moonR.magnitude();

        // angles are measured round the normal of the ship's orbit, so the ship always goes the positive way
        Vector3D normal = OrbitalElements.orbitNormal(ship, planet);
        double shipRate = shipR.cross(shipV).magnitude() / shipR.magnitudeSquared();
        // the moon's rate in the ship's direction (negative if it orbits the other way)
        double moonRate = moonR.cross(moonV).dot(normal) / moonR.magnitudeSquared();

        this.captureRadius = moon.getRadius() + captureAltitude;
        // v_inf depends on the target radius and the aim offset depends on v_inf: two passes settle it
        double targetRadius = moonDistance;
        double vInf = 0;
        double offset = 0;
        for (int i = 0; i < 3; i++) {
            HohmannTransfer guess = new HohmannTransfer(mu, shipR.magnitude(), targetRadius);
            double apoapsisSpeed = Math.sqrt(mu * (2.0 / targetRadius - 1.0 / guess.getTransferSemiMajorAxis()));
            vInf = Math.abs(moonV.magnitude() - apoapsisSpeed);
            offset = captureRadius * Math.sqrt(1.0 + 2.0 * moonMu / (captureRadius * vInf * vInf));
            targetRadius = moonDistance - offset;
        }
        this.arrivalSpeed = vInf;
        this.aimOffset = offset;
        this.transfer = new HohmannTransfer(mu, shipR.magnitude(), targetRadius);
        this.departureDeltaV = transfer.departureDeltaVFrom(shipV.magnitude());
        this.captureDeltaV = Math.sqrt(vInf * vInf + 2.0 * moonMu / captureRadius) - Math.sqrt(moonMu / captureRadius);

        this.currentPhase = normalize(Math.atan2(shipR.cross(moonR).dot(normal), shipR.dot(moonR)));
        this.requiredPhase = normalize(Math.PI - moonRate * transfer.getTransferTime());
        double closingRate = shipRate - moonRate;
        if (closingRate <= 0) {
            this.timeToWindow = Double.POSITIVE_INFINITY;
            this.synodicPeriod = Double.POSITIVE_INFINITY;
        } else {
            this.timeToWindow = normalize(currentPhase - requiredPhase) / closingRate;
            this.synodicPeriod = TWO_PI / closingRate;
        }
    }

    /**
     * @param captureAltitude the closest approach to aim for at the moon, above its surface, in meters
     */
    public static LunarTransfer plan(Body ship, CelestialBody planet, CelestialBody moon, double captureAltitude) {
        if (ship == null || planet == null || moon == null) {
            throw new IllegalArgumentException("Body cannot be null");
        }
        if (captureAltitude < 0) {
            throw new IllegalArgumentException("Capture altitude cannot be negative");
        }
        if (ship.getPosition().distanceTo(planet.getPosition()) == 0 || moon.getPosition().distanceTo(planet.getPosition()) == 0) {
            throw new IllegalArgumentException("Bodies cannot share a position with the planet");
        }
        return new LunarTransfer(ship, planet, moon, captureAltitude);
    }

    private static double normalize(double angle) {
        double result = angle % TWO_PI;
        return result < 0 ? result + TWO_PI : result;
    }

    public HohmannTransfer getTransfer() {
        return transfer;
    }

    /**
     * @return first burn from the ship's current speed, signed (prograde positive)
     */
    public double getDepartureDeltaV() {
        return departureDeltaV;
    }

    /**
     * @return how far ahead of the ship the moon is right now, in radians from 0 to 2 pi
     */
    public double getCurrentPhase() {
        return currentPhase;
    }

    /**
     * @return how far ahead the moon must be when burn 1 happens, in radians from 0 to 2 pi
     */
    public double getRequiredPhase() {
        return requiredPhase;
    }

    /**
     * @return seconds until the phase is right for burn 1, or infinity if it never will be
     */
    public double getTimeToWindow() {
        return timeToWindow;
    }

    /**
     * @return seconds between one window and the next (synodic period of the ship and moon)
     */
    public double getSynodicPeriod() {
        return synodicPeriod;
    }

    /**
     * When to start burn 1 so that its middle lands on the window (a finite burn
     * changes speed gradually, so it is centered on the ideal instant).
     * @return seconds from now until the engine should start; negative (down to
     *         minus the burn's length) means the burn should already be running
     */
    public double getTimeToBurnStart() {
        if (Double.isInfinite(timeToWindow)) {
            return timeToWindow;
        }
        double halfBurn = Spacecraft.burnDuration(departureDeltaV) / 2.0;
        double window = timeToWindow;
        if (window > synodicPeriod - halfBurn) {
            // the window was a moment ago and the burn around it is still going
            window -= synodicPeriod;
        }
        return window - halfBurn;
    }

    /**
     * Cut the engine when the orbit's apoapsis reaches this radius. A long burn
     * loses some efficiency, so burning to this apoapsis is more accurate than
     * burning for exactly the planned delta-v.
     * @return apoapsis radius from the planet's center, in meters
     */
    public double getTargetApoapsis() {
        return transfer.getTargetRadius();
    }

    public double getTransferTime() {
        return transfer.getTransferTime();
    }

    /**
     * @return the ship's speed relative to the moon when it arrives (v infinity)
     */
    public double getArrivalSpeed() {
        return arrivalSpeed;
    }

    /**
     * @return how far inside the moon's orbit the transfer's apoapsis is aimed, in meters
     */
    public double getAimOffset() {
        return aimOffset;
    }

    public double getCaptureRadius() {
        return captureRadius;
    }

    /**
     * @return retrograde burn at closest approach to end up in a circular orbit around the moon
     */
    public double getCaptureDeltaV() {
        return captureDeltaV;
    }
}
