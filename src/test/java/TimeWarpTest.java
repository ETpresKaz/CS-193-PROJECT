import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * TimeWarpTest
 * JUnit 5 tests for TimeWarp
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */
public class TimeWarpTest {

    @Test
    public void baseStepAtLowWarpTest() {
        assertEquals(TimeWarp.BASE_TIME_STEP, TimeWarp.timeStepFor(1), 0.0);
        assertEquals(TimeWarp.BASE_TIME_STEP, TimeWarp.timeStepFor(TimeWarp.FULL_PRECISION_WARP), 0.0);
    }

    @Test
    public void stepGrowsAboveThresholdTest() {
        assertEquals(2 * TimeWarp.BASE_TIME_STEP, TimeWarp.timeStepFor(2 * TimeWarp.FULL_PRECISION_WARP), 1e-12);
        assertEquals(16 * TimeWarp.BASE_TIME_STEP, TimeWarp.timeStepFor(16 * TimeWarp.FULL_PRECISION_WARP), 1e-12);
        // capped, so the fastest moons still get enough steps an orbit
        assertEquals(TimeWarp.MAX_TIME_STEP, TimeWarp.timeStepFor(TimeWarp.MAX_WARP), 1e-12);
    }

    @Test
    public void stepsPerSecondStayBoundedTest() {
        // simulated seconds per real second / step size = physics steps per real second
        double atThreshold = TimeWarp.FULL_PRECISION_WARP / TimeWarp.timeStepFor(TimeWarp.FULL_PRECISION_WARP);
        double belowCap = 1024 * TimeWarp.FULL_PRECISION_WARP;
        assertEquals(atThreshold, belowCap / TimeWarp.timeStepFor(belowCap), 1e-6);
        // past the cap the step count grows, but stays manageable (about 110,000 a second)
        assertTrue(TimeWarp.MAX_WARP / TimeWarp.timeStepFor(TimeWarp.MAX_WARP) < 120_000);
    }

    @Test
    public void fasterAndSlowerAreClampedTest() {
        assertEquals(2.0, TimeWarp.faster(1.0));
        assertEquals(TimeWarp.MAX_WARP, TimeWarp.faster(TimeWarp.MAX_WARP));
        assertEquals(TimeWarp.MIN_WARP, TimeWarp.slower(TimeWarp.MIN_WARP));
        assertEquals(4.0, TimeWarp.slower(8.0));
    }

    @Test
    public void invalidWarpTest() {
        assertThrows(IllegalArgumentException.class, () -> TimeWarp.timeStepFor(0));
        assertThrows(IllegalArgumentException.class, () -> TimeWarp.timeStepFor(Double.NaN));
    }
}
