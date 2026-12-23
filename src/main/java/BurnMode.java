/**
 * BurnMode enum
 * The directions the spacecraft can fire its engine in.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-11-27
 */

public enum BurnMode {
    NONE,
    PROGRADE,
    RETROGRADE,
    RADIAL_OUT,
    RADIAL_IN,
    // along the orbit's angular momentum r x v, which tilts the orbit's plane
    NORMAL,
    ANTI_NORMAL,
    // along the ship's heading, held still in space (the autopilot points the ship once, then burns)
    FIXED
}
