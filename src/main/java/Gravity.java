import java.util.List;

/**
 * Gravity class
 * Calculates the gravitational acceleration between two bodies in a 2D space.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-11-23
 */

public class Gravity {

    private Gravity() {
        // Prevent instantiation
    }

    public static Vector2D calculateAcceleration(Body source, Body target) {
        if (source == null) {
            throw new IllegalArgumentException("Source body cannot be null");
        }
        if (target == null) {
            throw new IllegalArgumentException("Target body cannot be null");
        }

        Vector2D planetPosition = source.getPosition();
        Vector2D objectPosition = target.getPosition();
        double dx = planetPosition.getX() - objectPosition.getX();
        double dy = planetPosition.getY() - objectPosition.getY();
        double distanceSquared = dx * dx + dy * dy;
        if (distanceSquared == 0) {
            throw new IllegalArgumentException("Source and target cannot occupy the same position");
        }
        double distance = Math.sqrt(distanceSquared);
        double scale = (Constants.GRAVITATIONAL_CONSTANT * source.getMass()) / (distanceSquared * distance);

        double ax = scale * dx;
        double ay = scale * dy;

        return new Vector2D(ax, ay);
    }

    /**
     * Sums the gravitational pull on target from every other body in the list.
     * The target itself is skipped if it appears in the list.
     */
    public static Vector2D totalAcceleration(Body target, List<? extends Body> bodies) {
        if (target == null) {
            throw new IllegalArgumentException("Target body cannot be null");
        }
        if (bodies == null) {
            throw new IllegalArgumentException("Body list cannot be null");
        }
        Vector2D total = new Vector2D(0, 0);
        for (Body source : bodies) {
            if (source == null) {
                throw new IllegalArgumentException("Body list cannot contain null");
            }
            if (source != target) {
                total = total.add(calculateAcceleration(source, target));
            }
        }
        return total;
    }
}
