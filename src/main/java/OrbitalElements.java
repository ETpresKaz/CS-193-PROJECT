/**
 * OrbitalElements class
 * Describes the shape of an orbit, worked out from a body's position and
 * velocity relative to the body it orbits (two-body approximation).
 *
 *   specific energy   e  = v^2 / 2 - mu / r
 *   semi-major axis   a  = -mu / (2 e)
 *   eccentricity      e  = ((v^2 - mu / r) r - (r . v) v) / mu
 *   angular momentum  h  = r x v              (a vector at right angles to the orbit's plane)
 *   inclination       i  = angle between h and +z (ecliptic north); over 90 degrees runs backwards
 *   periapsis         rp = h^2 / (mu (1 + e))
 *   apoapsis          ra = h^2 / (mu (1 - e))   (only for e < 1)
 *
 * Time to periapsis uses Kepler's equation:
 *   ellipse    cos E = (1 - r / a) / e,   M = E - e sin E,      n = sqrt(mu / a^3)
 *   hyperbola  cosh F = (1 - r / a) / e,  M = e sinh F - F,     n = sqrt(mu / -a^3)
 *
 * Distances are measured from the center of the central body.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */

public final class OrbitalElements {
    private final double mu;
    private final double radius;
    private final double speed;
    private final double specificEnergy;
    private final double semiMajorAxis;
    private final double eccentricity;
    private final double periapsis;
    private final double apoapsis;
    private final double period;
    private final double timeToPeriapsis;
    private final Vector3D normal;

    private OrbitalElements(double mu, Vector3D relativePosition, Vector3D relativeVelocity) {
        this.mu = mu;
        this.radius = relativePosition.magnitude();
        this.speed = relativeVelocity.magnitude();
        double speedSquared = relativeVelocity.magnitudeSquared();
        this.specificEnergy = speedSquared / 2.0 - mu / radius;
        Vector3D eccentricityVector = relativePosition.scale(speedSquared - mu / radius)
                .subtract(relativeVelocity.scale(relativePosition.dot(relativeVelocity)))
                .scale(1.0 / mu);
        this.eccentricity = eccentricityVector.magnitude();
        Vector3D angularMomentum = relativePosition.cross(relativeVelocity);
        this.normal = angularMomentum.magnitudeSquared() == 0 ? Vector3D.UNIT_Z : angularMomentum.normalize();
        double hSquaredOverMu = angularMomentum.magnitudeSquared() / mu;
        this.periapsis = hSquaredOverMu / (1.0 + eccentricity);
        if (specificEnergy < 0) {
            this.semiMajorAxis = -mu / (2.0 * specificEnergy);
            this.apoapsis = eccentricity < 1.0 ? hSquaredOverMu / (1.0 - eccentricity) : 2.0 * semiMajorAxis;
            this.period = 2.0 * Math.PI * Math.sqrt(Math.pow(semiMajorAxis, 3) / mu);
        } else {
            // escape trajectory: it never comes back
            this.semiMajorAxis = specificEnergy == 0 ? Double.POSITIVE_INFINITY : -mu / (2.0 * specificEnergy);
            this.apoapsis = Double.POSITIVE_INFINITY;
            this.period = Double.POSITIVE_INFINITY;
        }
        this.timeToPeriapsis = computeTimeToPeriapsis(relativePosition.dot(relativeVelocity));
    }

    private double computeTimeToPeriapsis(double radialDot) {
        if (eccentricity < 1e-9 || specificEnergy == 0) {
            // a circle has no periapsis to wait for
            return 0.0;
        }
        boolean approaching = radialDot < 0;
        if (specificEnergy < 0 && eccentricity < 1) {
            double cosE = Math.max(-1.0, Math.min(1.0, (1.0 - radius / semiMajorAxis) / eccentricity));
            double eccentricAnomaly = Math.acos(cosE);
            double meanAnomaly = eccentricAnomaly - eccentricity * Math.sin(eccentricAnomaly);
            double meanMotion = Math.sqrt(mu / Math.pow(semiMajorAxis, 3));
            // after periapsis (moving away) the next one is a full lap minus the time since this one
            return approaching ? meanAnomaly / meanMotion : (2.0 * Math.PI - meanAnomaly) / meanMotion;
        }
        if (!approaching) {
            // leaving on an escape path: it never reaches periapsis again
            return Double.POSITIVE_INFINITY;
        }
        double coshF = Math.max(1.0, (1.0 - radius / semiMajorAxis) / eccentricity);
        double hyperbolicAnomaly = Math.log(coshF + Math.sqrt(coshF * coshF - 1.0));
        double meanAnomaly = eccentricity * Math.sinh(hyperbolicAnomaly) - hyperbolicAnomaly;
        double meanMotion = Math.sqrt(mu / Math.pow(-semiMajorAxis, 3));
        return meanAnomaly / meanMotion;
    }

    /**
     * Orbit of body around central, using central's gravity only.
     */
    public static OrbitalElements of(Body body, Body central) {
        if (body == null || central == null) {
            throw new IllegalArgumentException("Body cannot be null");
        }
        Vector3D relativePosition = body.getPosition().subtract(central.getPosition());
        if (relativePosition.magnitudeSquared() == 0) {
            throw new IllegalArgumentException("Body and central body cannot occupy the same position");
        }
        Vector3D relativeVelocity = body.getVelocity().subtract(central.getVelocity());
        double mu = Constants.GRAVITATIONAL_CONSTANT * central.getMass();
        return new OrbitalElements(mu, relativePosition, relativeVelocity);
    }

    /**
     * The unit normal of a body's orbit around another (along r x v), or +z if
     * it has none (no motion, or moving straight toward or away).
     */
    public static Vector3D orbitNormal(Body body, Body central) {
        if (body == null || central == null) {
            throw new IllegalArgumentException("Body cannot be null");
        }
        Vector3D h = body.getPosition().subtract(central.getPosition())
                .cross(body.getVelocity().subtract(central.getVelocity()));
        return h.magnitudeSquared() == 0 ? Vector3D.UNIT_Z : h.normalize();
    }

    /**
     * @return unit vector at right angles to the orbit's plane, along r x v
     */
    public Vector3D getNormal() {
        return normal;
    }

    /**
     * @return angle between the orbit's plane and the ecliptic, in radians: 0 to pi, over pi/2 runs backwards
     */
    public double getInclination() {
        return normal.angle(Vector3D.UNIT_Z);
    }

    /**
     * @return G * M of the central body
     */
    public double getMu() {
        return mu;
    }

    public double getRadius() {
        return radius;
    }

    public double getSpeed() {
        return speed;
    }

    public double getSpecificEnergy() {
        return specificEnergy;
    }

    /**
     * @return semi-major axis in meters, negative for hyperbolic escape orbits
     */
    public double getSemiMajorAxis() {
        return semiMajorAxis;
    }

    public double getEccentricity() {
        return eccentricity;
    }

    public double getPeriapsis() {
        return periapsis;
    }

    /**
     * @return apoapsis in meters, or positive infinity on an escape trajectory
     */
    public double getApoapsis() {
        return apoapsis;
    }

    /**
     * @return orbital period in seconds, or positive infinity on an escape trajectory
     */
    public double getPeriod() {
        return period;
    }

    /**
     * @return seconds until the next periapsis, 0 for a circle, infinity when leaving on an escape path
     */
    public double getTimeToPeriapsis() {
        return timeToPeriapsis;
    }

    public boolean isBound() {
        return specificEnergy < 0;
    }
}
