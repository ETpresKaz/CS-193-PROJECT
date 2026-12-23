/**
 * HohmannTransfer class
 * The cheapest two-burn transfer between two circular orbits around the same body.
 *
 *   transfer orbit    a_t = (r1 + r2) / 2
 *   burn 1 (at r1)    dv1 = v_transfer(r1) - v_circular(r1)
 *   burn 2 (at r2)    dv2 = v_circular(r2) - v_transfer(r2)
 *   transfer time     t   = pi * sqrt(a_t^3 / mu)
 *
 * where v_transfer comes from the vis-viva equation v = sqrt(mu (2 / r - 1 / a)).
 * Delta-v values are signed along the direction of travel: positive means a
 * prograde burn, negative means retrograde (moving to a lower orbit).
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */

public final class HohmannTransfer {
    private final double mu;
    private final double startRadius;
    private final double targetRadius;
    private final double transferSemiMajorAxis;
    private final double departureDeltaV;
    private final double arrivalDeltaV;
    private final double transferTime;

    /**
     * @param mu G * M of the central body
     * @param startRadius radius of the starting circular orbit, from the body's center
     * @param targetRadius radius of the target circular orbit, from the body's center
     */
    public HohmannTransfer(double mu, double startRadius, double targetRadius) {
        if (mu <= 0) {
            throw new IllegalArgumentException("Mu must be positive");
        }
        if (startRadius <= 0 || targetRadius <= 0) {
            throw new IllegalArgumentException("Radius must be positive");
        }
        this.mu = mu;
        this.startRadius = startRadius;
        this.targetRadius = targetRadius;
        this.transferSemiMajorAxis = (startRadius + targetRadius) / 2.0;
        this.departureDeltaV = transferSpeedAt(startRadius) - circularSpeed(mu, startRadius);
        this.arrivalDeltaV = circularSpeed(mu, targetRadius) - transferSpeedAt(targetRadius);
        this.transferTime = Math.PI * Math.sqrt(Math.pow(transferSemiMajorAxis, 3) / mu);
    }

    /**
     * Plans a transfer starting from wherever the ship is now. The first burn is
     * measured against the ship's actual speed, so it is exact when the ship is
     * moving sideways to the body (a circular orbit, or at periapsis or apoapsis).
     */
    public static HohmannTransfer fromCurrentOrbit(Body ship, Body central, double targetRadius) {
        OrbitalElements current = OrbitalElements.of(ship, central);
        return new HohmannTransfer(current.getMu(), current.getRadius(), targetRadius);
    }

    public static double circularSpeed(double mu, double radius) {
        if (mu <= 0 || radius <= 0) {
            throw new IllegalArgumentException("Mu and radius must be positive");
        }
        return Math.sqrt(mu / radius);
    }

    private double transferSpeedAt(double radius) {
        return Math.sqrt(mu * (2.0 / radius - 1.0 / transferSemiMajorAxis));
    }

    /**
     * @param currentSpeed the ship's actual speed at the start radius
     * @return the first burn needed from that speed, signed (prograde positive)
     */
    public double departureDeltaVFrom(double currentSpeed) {
        return transferSpeedAt(startRadius) - currentSpeed;
    }

    public double getStartRadius() {
        return startRadius;
    }

    public double getTargetRadius() {
        return targetRadius;
    }

    public double getTransferSemiMajorAxis() {
        return transferSemiMajorAxis;
    }

    /**
     * @return first burn from a circular start orbit, signed (prograde positive)
     */
    public double getDepartureDeltaV() {
        return departureDeltaV;
    }

    /**
     * @return second burn to circularize at the target, signed (prograde positive)
     */
    public double getArrivalDeltaV() {
        return arrivalDeltaV;
    }

    public double getTotalDeltaV() {
        return Math.abs(departureDeltaV) + Math.abs(arrivalDeltaV);
    }

    /**
     * @return seconds from the first burn to the second (half the transfer orbit)
     */
    public double getTransferTime() {
        return transferTime;
    }
}
