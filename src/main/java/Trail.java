import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Trail class
 * Remembers recent positions of a body as offsets from the body it orbits,
 * so the path can be drawn even while that reference body moves.
 * A new point is only kept once the body has moved a set fraction of its
 * distance from the reference, so small orbits and huge ones both get
 * a similar number of points per lap.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */

public class Trail {
    public static final int DEFAULT_CAPACITY = 2000;
    public static final double DEFAULT_SPACING_FRACTION = 0.01;
    private final int capacity;
    private final double spacingFraction;
    private final Deque<Vector2D> points;

    public Trail() {
        this(DEFAULT_CAPACITY, DEFAULT_SPACING_FRACTION);
    }

    public Trail(int capacity, double spacingFraction) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Capacity must be positive");
        }
        if (spacingFraction < 0) {
            throw new IllegalArgumentException("Spacing fraction cannot be negative");
        }
        this.capacity = capacity;
        this.spacingFraction = spacingFraction;
        this.points = new ArrayDeque<>();
    }

    /**
     * Records an offset from the reference body if it is far enough from the last one.
     * @return true if the point was kept
     */
    public boolean record(Vector2D offset) {
        if (offset == null) {
            throw new IllegalArgumentException("Offset cannot be null");
        }
        Vector2D last = points.peekLast();
        if (last != null && last.distanceTo(offset) < spacingFraction * offset.magnitude()) {
            return false;
        }
        points.addLast(offset);
        if (points.size() > capacity) {
            points.removeFirst();
        }
        return true;
    }

    public void clear() {
        points.clear();
    }

    public int size() {
        return points.size();
    }

    public List<Vector2D> getPoints() {
        return new ArrayList<>(points);
    }
}
