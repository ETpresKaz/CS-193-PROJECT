import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * TrailTest
 * JUnit 5 tests for Trail
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */
public class TrailTest {

    @Test
    public void firstPointIsAlwaysKeptTest() {
        Trail trail = new Trail(10, 0.01);
        assertTrue(trail.record(new Vector2D(100, 0)));
        assertEquals(1, trail.size());
    }

    @Test
    public void closePointsAreSkippedTest() {
        Trail trail = new Trail(10, 0.01);
        trail.record(new Vector2D(1000, 0));
        // 1% of 1000 is 10, so a 5 m move is too small
        assertFalse(trail.record(new Vector2D(1000, 5)));
        assertTrue(trail.record(new Vector2D(1000, 20)));
        assertEquals(2, trail.size());
    }

    @Test
    public void oldestPointDroppedAtCapacityTest() {
        Trail trail = new Trail(3, 0.0);
        for (int i = 1; i <= 5; i++) {
            trail.record(new Vector2D(i, 0));
        }
        assertEquals(3, trail.size());
        assertEquals(3.0, trail.getPoints().get(0).getX());
        assertEquals(5.0, trail.getPoints().get(2).getX());
    }

    @Test
    public void clearTest() {
        Trail trail = new Trail();
        trail.record(new Vector2D(1, 0));
        trail.clear();
        assertEquals(0, trail.size());
        assertTrue(trail.getPoints().isEmpty());
    }

    @Test
    public void getPointsIsACopyTest() {
        Trail trail = new Trail();
        trail.record(new Vector2D(1, 0));
        trail.getPoints().clear();
        assertEquals(1, trail.size());
    }

    @Test
    public void invalidArgumentsTest() {
        assertThrows(IllegalArgumentException.class, () -> new Trail(0, 0.01));
        assertThrows(IllegalArgumentException.class, () -> new Trail(10, -1));
        assertThrows(IllegalArgumentException.class, () -> new Trail().record(null));
    }
}
