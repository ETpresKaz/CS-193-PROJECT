import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Simulation class
 * Manages the overall simulation logic: every body pulls on every other,
 * the ship burns relative to whichever body it is currently orbiting,
 * and the simulation stops if the ship hits a surface.
 * @author Ethan Kazenske
 * @version 2.0
 * @since 2026-11-23
 */

public class Simulation {
    private final List<CelestialBody> celestialBodies;
    private final List<Body> allBodies;
    private final Spacecraft ship;
    private final PhysicsEngine physicsEngine;
    private final Trail shipTrail;
    private final Map<CelestialBody, Trail> bodyTrails;
    private boolean running;
    private double simulationTime;
    private double timeStep;
    private CelestialBody referenceBody;
    private CelestialBody crashedInto;

    public Simulation(CelestialBody earth, Spacecraft ship, double timeStep) {
        this(earth == null ? null : List.of(earth), ship, timeStep);
    }

    /**
     * @param celestialBodies the planets and moons, the first one is the primary (Earth)
     */
    public Simulation(List<CelestialBody> celestialBodies, Spacecraft ship, double timeStep) {
        if (celestialBodies == null || celestialBodies.isEmpty() || ship == null) {
            throw new IllegalArgumentException("Body cannot be null");
        }
        for (CelestialBody body : celestialBodies) {
            if (body == null) {
                throw new IllegalArgumentException("Body cannot be null");
            }
        }
        if (timeStep <= 0) {
            throw new IllegalArgumentException("Time step must be positive");
        }
        this.celestialBodies = Collections.unmodifiableList(new ArrayList<>(celestialBodies));
        List<Body> everything = new ArrayList<>(celestialBodies);
        everything.add(ship);
        this.allBodies = Collections.unmodifiableList(everything);
        this.ship = ship;
        this.timeStep = timeStep;
        this.physicsEngine = new PhysicsEngine();
        this.running = false;
        this.simulationTime = 0.0;
        this.shipTrail = new Trail();
        this.bodyTrails = new LinkedHashMap<>();
        for (int i = 1; i < this.celestialBodies.size(); i++) {
            this.bodyTrails.put(this.celestialBodies.get(i), new Trail());
        }
        this.referenceBody = findReferenceBody();
        recordTrails();
    }

    public void update() {
        if (!running) {
            return;
        }
        Vector2D thrust = ship.getThrustAcceleration(referenceBody);
        // the ship only rotates when it burns: point the nose along the thrust
        ship.setHeading(thrust);
        physicsEngine.updateAll(allBodies, Map.of(ship, thrust), timeStep);
        ship.recordDeltaV(thrust.magnitude() * timeStep);
        simulationTime += timeStep;

        CelestialBody newReference = findReferenceBody();
        if (newReference != referenceBody) {
            // old trail was relative to a different body, it would draw in the wrong place
            referenceBody = newReference;
            shipTrail.clear();
        }
        recordTrails();
        checkForCrash();
    }

    /**
     * Radius of the region where a moon's gravity dominates over its primary's
     * (Laplace sphere of influence): r = a * (m / M)^(2/5).
     */
    public static double sphereOfInfluenceRadius(Body body, Body primary) {
        if (body == null || primary == null) {
            throw new IllegalArgumentException("Body cannot be null");
        }
        double distance = body.getPosition().distanceTo(primary.getPosition());
        return distance * Math.pow(body.getMass() / primary.getMass(), 0.4);
    }

    /**
     * The body the ship is currently orbiting: the smallest sphere of influence
     * the ship is inside, otherwise the primary.
     */
    private CelestialBody findReferenceBody() {
        CelestialBody primary = getEarth();
        CelestialBody best = primary;
        double bestRadius = Double.POSITIVE_INFINITY;
        for (int i = 1; i < celestialBodies.size(); i++) {
            CelestialBody body = celestialBodies.get(i);
            double soi = sphereOfInfluenceRadius(body, primary);
            if (ship.getPosition().distanceTo(body.getPosition()) < soi && soi < bestRadius) {
                best = body;
                bestRadius = soi;
            }
        }
        return best;
    }

    private void recordTrails() {
        shipTrail.record(ship.getPosition().subtract(referenceBody.getPosition()));
        Vector2D primaryPosition = getEarth().getPosition();
        for (Map.Entry<CelestialBody, Trail> entry : bodyTrails.entrySet()) {
            entry.getValue().record(entry.getKey().getPosition().subtract(primaryPosition));
        }
    }

    private void checkForCrash() {
        for (CelestialBody body : celestialBodies) {
            if (ship.getPosition().distanceTo(body.getPosition()) <= body.getRadius()) {
                crashedInto = body;
                running = false;
                ship.setBurnMode(BurnMode.NONE);
                return;
            }
        }
    }

    public void start() {
        if (crashedInto != null) {
            return;
        }
        running = true;
    }

    public void pause() {
        running = false;
    }

    public boolean isRunning() {
        return running;
    }

    public boolean hasCrashed() {
        return crashedInto != null;
    }

    /**
     * @return the body the ship crashed into, or null if it has not crashed
     */
    public CelestialBody getCrashedInto() {
        return crashedInto;
    }

    public double getSimulationTime() {
        return simulationTime;
    }

    public double getTimeStep() {
        return timeStep;
    }

    public void setTimeStep(double timeStep) {
        if (timeStep <= 0 || Double.isNaN(timeStep)) {
            throw new IllegalArgumentException("Time step must be positive");
        }
        this.timeStep = timeStep;
    }

    public CelestialBody getEarth() {
        return celestialBodies.get(0);
    }

    public CelestialBody getReferenceBody() {
        return referenceBody;
    }

    public List<CelestialBody> getCelestialBodies() {
        return celestialBodies;
    }

    public List<Body> getAllBodies() {
        return allBodies;
    }

    public Spacecraft getShip() {
        return ship;
    }

    /**
     * @return the ship's recent path, as offsets from the current reference body
     */
    public Trail getShipTrail() {
        return shipTrail;
    }

    /**
     * @return the recent path of a moon, as offsets from the primary, or null for the primary
     */
    public Trail getBodyTrail(CelestialBody body) {
        return bodyTrails.get(body);
    }
}
