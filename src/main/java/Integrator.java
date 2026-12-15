import java.util.List;
import java.util.Map;

/**
 * Integrator class
 * Performs numerical integration for updating body positions and velocities.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-11-23
 */

public class Integrator {

    public void step(Body body, Body ship, double dt) {
        step(body, ship, new Vector2D(0, 0), dt);
    }

    public void step(Body body, Body ship, Vector2D thrust, double dt) {
        if (body == null || ship == null) {
            throw new IllegalArgumentException("Body and ship cannot be null");
        }
        if (thrust == null) {
            throw new IllegalArgumentException("Thrust cannot be null");
        }
        if (dt <= 0) {
            throw new IllegalArgumentException("Time step must be positive");
        }
        Vector2D oldAcceleration = Gravity.calculateAcceleration(body, ship).add(thrust);
        // velocity verlet
        // s_new = s_old + v_old * dt + 1/2 * a_old * dt^2
        Vector2D newPosition = ship.getPosition().add(ship.getVelocity().scale(dt)).add(oldAcceleration.scale(0.5 * dt * dt));
        ship.setPosition(newPosition);
        Vector2D newAcceleration = Gravity.calculateAcceleration(body, ship).add(thrust);
        Vector2D averageAcceleration = oldAcceleration.add(newAcceleration).scale(0.5);
        Vector2D newVelocity = ship.getVelocity().add(averageAcceleration.scale(dt));
        ship.setVelocity(newVelocity);
        ship.setAcceleration(newAcceleration);
    }

    /**
     * Advances every body together with velocity verlet, where each body is
     * pulled by every other body (N-body). All positions are updated before
     * any new accelerations are computed, so the forces stay symmetric.
     * @param bodies every body in the system, each one moves
     * @param thrusts extra (non-gravity) acceleration per body, missing bodies get none; may be null
     * @param dt time step in seconds
     */
    public void stepAll(List<? extends Body> bodies, Map<? extends Body, Vector2D> thrusts, double dt) {
        if (bodies == null) {
            throw new IllegalArgumentException("Body list cannot be null");
        }
        if (dt <= 0) {
            throw new IllegalArgumentException("Time step must be positive");
        }
        int n = bodies.size();
        Vector2D[] extra = new Vector2D[n];
        for (int i = 0; i < n; i++) {
            Body body = bodies.get(i);
            if (body == null) {
                throw new IllegalArgumentException("Body list cannot contain null");
            }
            Vector2D thrust = thrusts == null ? null : thrusts.get(body);
            extra[i] = thrust == null ? new Vector2D(0, 0) : thrust;
        }

        // 1. old accelerations for every body
        Vector2D[] oldAccelerations = new Vector2D[n];
        for (int i = 0; i < n; i++) {
            oldAccelerations[i] = Gravity.totalAcceleration(bodies.get(i), bodies).add(extra[i]);
        }
        // 2. move every body: s_new = s_old + v_old * dt + 1/2 * a_old * dt^2
        for (int i = 0; i < n; i++) {
            Body body = bodies.get(i);
            body.setPosition(body.getPosition().add(body.getVelocity().scale(dt)).add(oldAccelerations[i].scale(0.5 * dt * dt)));
        }
        // 3. new accelerations from the new positions
        Vector2D[] newAccelerations = new Vector2D[n];
        for (int i = 0; i < n; i++) {
            newAccelerations[i] = Gravity.totalAcceleration(bodies.get(i), bodies).add(extra[i]);
        }
        // 4. velocities from the average acceleration
        for (int i = 0; i < n; i++) {
            Body body = bodies.get(i);
            Vector2D averageAcceleration = oldAccelerations[i].add(newAccelerations[i]).scale(0.5);
            body.setVelocity(body.getVelocity().add(averageAcceleration.scale(dt)));
            body.setAcceleration(newAccelerations[i]);
        }
    }

}
