import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class CameraTest {

    private static final double EPSILON = 1e-9;

// constructor validation

    @Test
    public void testInvalidConstructorArgs() {
        assertThrows(IllegalArgumentException.class, () -> new Camera(0, 100, 100));
        assertThrows(IllegalArgumentException.class, () -> new Camera(1, 0, 100));
        assertThrows(IllegalArgumentException.class, () -> new Camera(1, 100, -1));
    }

// world to screen

    @Test
    public void testOriginMapsToViewportCenter() {
        Camera camera = new Camera(2.0, 200, 100);
        assertEquals(100.0, camera.worldToScreenX(0), EPSILON);
        assertEquals(50.0, camera.worldToScreenY(0), EPSILON);
    }

    @Test
    public void testYAxisIsFlipped() {
        Camera camera = new Camera(2.0, 200, 100);
        assertEquals(30.0, camera.worldToScreenY(10), EPSILON);
    }

// center / following

    @Test
    public void testCenterMapsToViewportCenter() {
        Camera camera = new Camera(2.0, 200, 100);
        camera.setCenter(new Vector2D(500, -300));
        assertEquals(100.0, camera.worldToScreenX(500), EPSILON);
        assertEquals(50.0, camera.worldToScreenY(-300), EPSILON);
        assertEquals(80.0, camera.worldToScreenX(490), EPSILON);
    }

    @Test
    public void testNullCenterThrows() {
        Camera camera = new Camera(1.0, 100, 100);
        assertThrows(IllegalArgumentException.class, () -> camera.setCenter(null));
    }

// zoom

    @Test
    public void testDefaultZoomIsOne() {
        Camera camera = new Camera(3.0, 100, 100);
        assertEquals(1.0, camera.getZoom(), EPSILON);
        assertEquals(3.0, camera.getScale(), EPSILON);
    }

    @Test
    public void testZoomByChangesScale() {
        Camera camera = new Camera(3.0, 100, 100);
        camera.zoomBy(2.0);
        assertEquals(2.0, camera.getZoom(), EPSILON);
        assertEquals(6.0, camera.getScale(), EPSILON);
        assertEquals(50.0 + 10 * 6.0, camera.worldToScreenX(10), EPSILON);
    }

    @Test
    public void testZoomIsClamped() {
        Camera camera = new Camera(1.0, 100, 100);
        camera.setZoom(1e9);
        assertEquals(Camera.MAX_ZOOM, camera.getZoom(), EPSILON);
        camera.setZoom(1e-9);
        assertEquals(Camera.MIN_ZOOM, camera.getZoom(), EPSILON);
    }

    @Test
    public void testResetZoom() {
        Camera camera = new Camera(1.0, 100, 100);
        camera.zoomBy(5.0);
        camera.resetZoom();
        assertEquals(1.0, camera.getZoom(), EPSILON);
    }

    @Test
    public void testInvalidZoomThrows() {
        Camera camera = new Camera(1.0, 100, 100);
        assertThrows(IllegalArgumentException.class, () -> camera.zoomBy(0));
        assertThrows(IllegalArgumentException.class, () -> camera.zoomBy(-2));
        assertThrows(IllegalArgumentException.class, () -> camera.setZoom(Double.NaN));
    }

    @Test
    public void setViewRadiusFitsTheShorterSideTest() {
        Camera camera = new Camera(1e-5, 1200, 800);
        camera.setViewRadius(1e7);
        // 1e7 m fills half of the 800 px side
        assertEquals(400.0, 1e7 * camera.getScale(), 1e-6);
        assertThrows(IllegalArgumentException.class, () -> camera.setViewRadius(0));
    }

    @Test
    public void isOnScreenTest() {
        Camera camera = new Camera(1.0, 800, 600);
        // the center is the middle of the screen
        assertTrue(camera.isOnScreen(new Vector2D(0, 0), 0));
        assertTrue(camera.isOnScreen(new Vector2D(399, 299), 0));
        assertFalse(camera.isOnScreen(new Vector2D(410, 0), 0));
        assertTrue(camera.isOnScreen(new Vector2D(410, 0), 20));
        camera.setCenter(new Vector2D(1000, 0));
        assertFalse(camera.isOnScreen(new Vector2D(0, 0), 0));
    }
}
