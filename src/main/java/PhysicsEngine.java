import java.util.List;
import java.util.Map;

/**
 * PhysicsEngine class
 * Manages the physics simulation for bodies.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-11-23
 */

public class PhysicsEngine {
    private final Integrator integrator;

    public PhysicsEngine() {
        this.integrator = new Integrator();
    }

    public void update(Body body, Body ship, double dt) {
        this.integrator.step(body, ship, dt);
    }

    public void update(Body body, Body ship, Vector3D thrust, double dt) {
        this.integrator.step(body, ship, thrust, dt);
    }

    /**
     * Moves the planets and moons together, then the ships through them (see Integrator.stepSystem).
     * @return for each ship, the index of the body it hit, or -1
     */
    public int[] updateSystem(List<? extends Body> bodies, double[] radii, List<? extends Body> ships,
            Map<? extends Body, Vector3D> thrusts, double dt) {
        return this.integrator.stepSystem(bodies, radii, ships, thrusts, dt);
    }

    public void updateAll(List<? extends Body> bodies, Map<? extends Body, Vector3D> thrusts, double dt) {
        this.integrator.stepAll(bodies, thrusts, dt);
    }
}
