import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Simulation class
 * Manages the overall simulation logic: every planet and moon pulls on every
 * other (full N-body gravity), ships are pulled by all of them (but are far too
 * light to pull back), each ship burns relative to whichever body it is
 * currently orbiting, and a ship that hits a surface is out of the flight.
 * Each step moves the bodies once, then each ship in as many shorter steps as
 * its orbit needs, so time can run fast without low orbits falling apart.
 *
 * Bodies form a hierarchy. The first celestial body is the central body
 * (Earth); every other body orbits its declared parent, or the central body
 * if it declares none. Spheres of influence are measured against each body's
 * parent, so moons of other planets work the same way the Moon does.

 * @author Ethan Kazenske
 * @version 3.0
 * @since 2026-11-23
 */

public class Simulation {
    private final List<CelestialBody> celestialBodies;
    private final List<Spacecraft> ships;
    private final List<Spacecraft> shipsView;
    private final List<Body> allBodies;
    private final List<Body> allBodiesView;
    private final Map<CelestialBody, CelestialBody> parents;
    private final Map<CelestialBody, Trail> bodyTrails;
    private final Map<Spacecraft, ShipState> shipStates;
    private final PhysicsEngine physicsEngine;
    private final double[] radii;
    private boolean running;
    private double simulationTime;
    private double timeStep;

    /**
     * Everything the simulation tracks about one ship.
     */
    private static final class ShipState {
        private final Trail trail = new Trail();
        private CelestialBody referenceBody;
        private CelestialBody crashedInto;
        // where the wreck sits relative to the body it hit, so it rides along with it
        private Vector3D crashOffset;
    }

    public Simulation(CelestialBody centralBody, Spacecraft ship, double timeStep) {
        this(centralBody == null ? null : List.of(centralBody), ship, timeStep);
    }

    public Simulation(List<CelestialBody> celestialBodies, Spacecraft ship, double timeStep) {
        this(celestialBodies, ship == null ? null : List.of(ship), timeStep);
    }

    /**
     * @param celestialBodies the planets and moons; the first one is the central body (Earth)
     * @param ships the spacecraft to start with (may be empty; more can be added with addShip)
     */
    public Simulation(List<CelestialBody> celestialBodies, List<Spacecraft> ships, double timeStep) {
        if (celestialBodies == null || celestialBodies.isEmpty() || ships == null) {
            throw new IllegalArgumentException("Body cannot be null");
        }
        if (timeStep <= 0) {
            throw new IllegalArgumentException("Time step must be positive");
        }
        requireDistinct(celestialBodies);
        requireDistinct(ships);
        this.celestialBodies = Collections.unmodifiableList(new ArrayList<>(celestialBodies));
        this.ships = new ArrayList<>(ships);
        this.shipsView = Collections.unmodifiableList(this.ships);
        this.parents = resolveParents(this.celestialBodies);
        this.allBodies = new ArrayList<>(this.celestialBodies);
        this.allBodies.addAll(this.ships);
        this.allBodiesView = Collections.unmodifiableList(this.allBodies);
        this.timeStep = timeStep;
        this.physicsEngine = new PhysicsEngine();
        this.radii = new double[this.celestialBodies.size()];
        for (int i = 0; i < radii.length; i++) {
            radii[i] = this.celestialBodies.get(i).getRadius();
        }
        this.running = false;
        this.simulationTime = 0.0;
        this.bodyTrails = new LinkedHashMap<>();
        for (int i = 1; i < this.celestialBodies.size(); i++) {
            this.bodyTrails.put(this.celestialBodies.get(i), new Trail());
        }
        this.shipStates = new IdentityHashMap<>();
        for (Spacecraft ship : this.ships) {
            this.shipStates.put(ship, new ShipState());
        }
        for (Spacecraft ship : this.ships) {
            shipStates.get(ship).referenceBody = findReferenceBody(ship);
        }
        recordTrails();
    }

    /**
     * Adds a ship to the running simulation. Its name must not already be used.
     */
    public void addShip(Spacecraft ship) {
        if (ship == null) {
            throw new IllegalArgumentException("Ship cannot be null");
        }
        for (Body body : allBodies) {
            if (body == ship || body.getName().equals(ship.getName())) {
                throw new IllegalArgumentException("Something called " + ship.getName() + " is already in the simulation");
            }
        }
        ships.add(ship);
        allBodies.add(ship);
        ShipState state = new ShipState();
        shipStates.put(ship, state);
        state.referenceBody = findReferenceBody(ship);
        state.trail.record(ship.getPosition().subtract(state.referenceBody.getPosition()));
    }

    /**
     * Puts a ship (crashed or not) at a new position and velocity, with the engine
     * off and a fresh trail, as if it had just been launched there.
     */
    public void relaunch(Spacecraft ship, Vector3D position, Vector3D velocity) {
        ShipState state = state(ship);
        if (position == null || velocity == null) {
            throw new IllegalArgumentException("Position and velocity cannot be null");
        }
        ship.setPosition(position);
        ship.setVelocity(velocity);
        ship.setBurnMode(BurnMode.NONE);
        ship.setThrottle(1.0);
        ship.setHeading(velocity);
        state.crashedInto = null;
        state.crashOffset = null;
        state.referenceBody = findReferenceBody(ship);
        state.trail.clear();
        state.trail.record(position.subtract(state.referenceBody.getPosition()));
    }

    /**
     * @return the ship with this name, or null if there is none
     */
    public Spacecraft getShip(String name) {
        for (Spacecraft ship : ships) {
            if (ship.getName().equals(name)) {
                return ship;
            }
        }
        return null;
    }

    private static void requireDistinct(List<? extends Body> bodies) {
        Set<Body> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Body body : bodies) {
            if (body == null) {
                throw new IllegalArgumentException("Body cannot be null");
            }
            if (!seen.add(body)) {
                throw new IllegalArgumentException("Body " + body.getName() + " is listed twice");
            }
        }
    }

    /**
     * Works out who orbits whom. A body without a declared parent orbits the
     * central body. Every parent must be in the list, names must be unique,
     * and following parents upward must always reach the central body.
     */
    /**
     * A detached copy of the planets and moons and one ship, at the same moment,
     * for working something out on another thread while this simulation is left
     * alone. Bodies keep their names and order; the copy has no other ships.
     * @return the copy, whose only ship is the copy of this one
     */
    public Simulation snapshot(Spacecraft ship) {
        state(ship);
        Map<CelestialBody, CelestialBody> copies = new IdentityHashMap<>();
        List<CelestialBody> bodies = new ArrayList<>();
        for (CelestialBody body : celestialBodies) {
            bodies.add(copyOf(body, copies));
        }
        Spacecraft shipCopy = new Spacecraft(ship.getName(), ship.getMass(), ship.getPosition(), ship.getVelocity());
        Simulation copy = new Simulation(bodies, shipCopy, timeStep);
        copy.simulationTime = simulationTime;
        return copy;
    }

    private static CelestialBody copyOf(CelestialBody body, Map<CelestialBody, CelestialBody> copies) {
        CelestialBody copy = copies.get(body);
        if (copy == null) {
            CelestialBody parent = body.getParent() == null ? null : copyOf(body.getParent(), copies);
            copy = new CelestialBody(body.getName(), body.getMass(), body.getPosition(), body.getVelocity(),
                    body.getRadius(), parent, body.getColor());
            copies.put(body, copy);
        }
        return copy;
    }

    private static Map<CelestialBody, CelestialBody> resolveParents(List<CelestialBody> bodies) {
        CelestialBody central = bodies.get(0);
        if (central.getParent() != null) {
            throw new IllegalArgumentException("The central body " + central.getName() + " cannot have a parent");
        }
        Set<String> names = new HashSet<>();
        for (CelestialBody body : bodies) {
            if (!names.add(body.getName())) {
                throw new IllegalArgumentException("Two celestial bodies are named " + body.getName());
            }
        }
        Map<CelestialBody, CelestialBody> result = new IdentityHashMap<>();
        for (int i = 1; i < bodies.size(); i++) {
            CelestialBody body = bodies.get(i);
            CelestialBody parent = body.getParent() == null ? central : body.getParent();
            if (!bodies.contains(parent)) {
                throw new IllegalArgumentException("Parent of " + body.getName() + " is not in the simulation");
            }
            result.put(body, parent);
        }
        // every chain of parents must end at the central body (no loops)
        for (CelestialBody body : bodies) {
            CelestialBody current = body;
            for (int steps = 0; current != central; steps++) {
                if (steps > bodies.size()) {
                    throw new IllegalArgumentException("Parents of " + body.getName() + " form a loop");
                }
                current = result.get(current);
            }
        }
        return result;
    }

    public void update() {
        if (!running) {
            return;
        }
        List<Spacecraft> moving = new ArrayList<>();
        Map<Spacecraft, Vector3D> thrusts = new IdentityHashMap<>();
        for (Spacecraft ship : ships) {
            ShipState state = shipStates.get(ship);
            if (state.crashedInto != null) {
                continue;
            }
            Vector3D thrust = ship.getThrustAcceleration(
                    ship.getBurnReference() != null ? ship.getBurnReference() : state.referenceBody);
            // the ship only rotates when it burns: point the nose along the thrust
            ship.setHeading(thrust);
            thrusts.put(ship, thrust);
            moving.add(ship);
        }
        // planets and moons move together; each ship then takes as many short steps as its orbit needs
        physicsEngine.updateSystem(celestialBodies, radii, moving, thrusts, timeStep);
        for (Map.Entry<Spacecraft, Vector3D> entry : thrusts.entrySet()) {
            entry.getKey().recordDeltaV(entry.getValue().magnitude() * timeStep);
        }
        simulationTime += timeStep;
        moveWrecks();

        for (Spacecraft ship : ships) {
            ShipState state = shipStates.get(ship);
            if (state.crashedInto != null) {
                continue;
            }
            CelestialBody newReference = findReferenceBody(ship);
            if (newReference != state.referenceBody) {
                // old trail was relative to a different body, it would draw in the wrong place
                state.referenceBody = newReference;
                state.trail.clear();
            }
        }
        recordTrails();
        checkForCrashes();
    }

    /**
     * Keeps each crashed ship on the surface where it hit, moving with that body.
     */
    private void moveWrecks() {
        for (Spacecraft ship : ships) {
            ShipState state = shipStates.get(ship);
            if (state.crashedInto != null) {
                ship.setPosition(state.crashedInto.getPosition().add(state.crashOffset));
                ship.setVelocity(state.crashedInto.getVelocity());
            }
        }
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
     * Sphere of influence of a body in this simulation, measured against its parent.
     * @return the radius in meters, or infinity for the central body
     */
    public double sphereOfInfluenceRadius(CelestialBody body) {
        CelestialBody parent = getParent(body);
        return parent == null ? Double.POSITIVE_INFINITY : sphereOfInfluenceRadius(body, parent);
    }

    /**
     * The body the ship is currently orbiting: the smallest sphere of influence
     * the ship is inside, otherwise the central body. Spheres of influence nest
     * (a moon's is inside its planet's), so the smallest one is the innermost.
     */
    private CelestialBody findReferenceBody(Spacecraft ship) {
        CelestialBody best = getCentralBody();
        double bestRadius = Double.POSITIVE_INFINITY;
        for (int i = 1; i < celestialBodies.size(); i++) {
            CelestialBody body = celestialBodies.get(i);
            double soi = sphereOfInfluenceRadius(body);
            if (ship.getPosition().distanceTo(body.getPosition()) < soi && soi < bestRadius) {
                best = body;
                bestRadius = soi;
            }
        }
        return best;
    }

    private void recordTrails() {
        for (Spacecraft ship : ships) {
            ShipState state = shipStates.get(ship);
            if (state.crashedInto == null) {
                state.trail.record(ship.getPosition().subtract(state.referenceBody.getPosition()));
            }
        }
        for (Map.Entry<CelestialBody, Trail> entry : bodyTrails.entrySet()) {
            CelestialBody body = entry.getKey();
            entry.getValue().record(body.getPosition().subtract(getParent(body).getPosition()));
        }
    }

    private void checkForCrashes() {
        for (Spacecraft ship : ships) {
            ShipState state = shipStates.get(ship);
            if (state.crashedInto != null) {
                continue;
            }
            for (CelestialBody body : celestialBodies) {
                Vector3D offset = ship.getPosition().subtract(body.getPosition());
                if (offset.magnitude() <= body.getRadius()) {
                    state.crashedInto = body;
                    // rest the wreck on the surface where it came down
                    state.crashOffset = offset.magnitudeSquared() == 0
                            ? new Vector3D(body.getRadius(), 0) : offset.normalize().scale(body.getRadius());
                    ship.setPosition(body.getPosition().add(state.crashOffset));
                    ship.setVelocity(body.getVelocity());
                    ship.setBurnMode(BurnMode.NONE);
                    break;
                }
            }
        }
        if (!ships.isEmpty() && allShipsCrashed()) {
            running = false;
        }
    }

    /**
     * Starts or resumes the simulation; does nothing once every ship has crashed
     * (a simulation with no ships can always run).
     */
    public void start() {
        if (allShipsCrashed()) {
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

    /**
     * @return true if there is at least one ship and every one has crashed
     */
    public boolean allShipsCrashed() {
        if (ships.isEmpty()) {
            return false;
        }
        for (Spacecraft ship : ships) {
            if (shipStates.get(ship).crashedInto == null) {
                return false;
            }
        }
        return true;
    }

    public boolean hasCrashed(Spacecraft ship) {
        return state(ship).crashedInto != null;
    }

    /**
     * @return the body the ship crashed into, or null if it has not crashed
     */
    public CelestialBody getCrashedInto(Spacecraft ship) {
        return state(ship).crashedInto;
    }

    /**
     * @return whether the first ship has crashed
     */
    public boolean hasCrashed() {
        return hasCrashed(getShip());
    }

    /**
     * @return the body the first ship crashed into, or null if it has not crashed
     */
    public CelestialBody getCrashedInto() {
        return getCrashedInto(getShip());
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

    /**
     * @return the top of the body hierarchy (the first celestial body, Earth)
     */
    public CelestialBody getCentralBody() {
        return celestialBodies.get(0);
    }

    /**
     * @return the body this one orbits, or null for the central body
     */
    public CelestialBody getParent(CelestialBody body) {
        if (body == null || !celestialBodies.contains(body)) {
            throw new IllegalArgumentException("Body is not part of this simulation");
        }
        return parents.get(body);
    }

    /**
     * @return the bodies that orbit this one directly, in list order
     */
    public List<CelestialBody> getChildren(CelestialBody body) {
        getParent(body);
        List<CelestialBody> children = new ArrayList<>();
        for (CelestialBody candidate : celestialBodies) {
            if (parents.get(candidate) == body) {
                children.add(candidate);
            }
        }
        return Collections.unmodifiableList(children);
    }

    /**
     * @return the celestial body with this name, or null if there is none
     */
    public CelestialBody getBody(String name) {
        for (CelestialBody body : celestialBodies) {
            if (body.getName().equals(name)) {
                return body;
            }
        }
        return null;
    }

    public CelestialBody getReferenceBody(Spacecraft ship) {
        return state(ship).referenceBody;
    }

    /**
     * @return the body the first ship is orbiting
     */
    public CelestialBody getReferenceBody() {
        return getReferenceBody(getShip());
    }

    public List<CelestialBody> getCelestialBodies() {
        return celestialBodies;
    }

    /**
     * @return every celestial body followed by every ship
     */
    public List<Body> getAllBodies() {
        return allBodiesView;
    }

    public List<Spacecraft> getShips() {
        return shipsView;
    }

    /**
     * @return the first ship, handy when a simulation has only one
     * @throws IllegalStateException if there are no ships
     */
    public Spacecraft getShip() {
        if (ships.isEmpty()) {
            throw new IllegalStateException("The simulation has no ships");
        }
        return ships.get(0);
    }

    /**
     * @return the ship's recent path, as offsets from its current reference body
     */
    public Trail getShipTrail(Spacecraft ship) {
        return state(ship).trail;
    }

    /**
     * @return the first ship's recent path, as offsets from its current reference body
     */
    public Trail getShipTrail() {
        return getShipTrail(getShip());
    }

    /**
     * @return the recent path of a body, as offsets from its parent, or null for the central body
     */
    public Trail getBodyTrail(CelestialBody body) {
        return bodyTrails.get(body);
    }

    private ShipState state(Spacecraft ship) {
        ShipState state = ship == null ? null : shipStates.get(ship);
        if (state == null) {
            throw new IllegalArgumentException("Ship is not part of this simulation");
        }
        return state;
    }
}
