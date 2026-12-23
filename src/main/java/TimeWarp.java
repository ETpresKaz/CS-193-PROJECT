/**
 * TimeWarp class
 * Picks the physics time step for a given time warp. Up to
 * FULL_PRECISION_WARP the base step is used; above that the step grows
 * with the warp so the number of physics steps per frame stays bounded.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */

public final class TimeWarp {
    public static final double BASE_TIME_STEP = 0.1;
    public static final double MIN_WARP = 1.0;
    public static final double MAX_WARP = 33554432.0;
    public static final double FULL_PRECISION_WARP = 4096.0;
    // longest step for the planets and moons: Phobos, the fastest moon, still gets 90 steps an orbit
    public static final double MAX_TIME_STEP = 300.0;

    private TimeWarp() {
        // Prevent instantiation
    }

    public static double timeStepFor(double warp) {
        if (warp <= 0 || Double.isNaN(warp)) {
            throw new IllegalArgumentException("Warp must be positive");
        }
        return Math.min(MAX_TIME_STEP, BASE_TIME_STEP * Math.max(1.0, warp / FULL_PRECISION_WARP));
    }

    public static double faster(double warp) {
        return Math.min(warp * 2, MAX_WARP);
    }

    public static double slower(double warp) {
        return Math.max(warp / 2, MIN_WARP);
    }
}
