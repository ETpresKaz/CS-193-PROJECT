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
        assertEquals(100.0, camera.worldToScreenX(new Vector3D(0, 0)), EPSILON);
        assertEquals(50.0, camera.worldToScreenY(new Vector3D(0, 0)), EPSILON);
    }

    @Test
    public void testYAxisIsFlipped() {
        Camera camera = new Camera(2.0, 200, 100);
        assertEquals(30.0, camera.worldToScreenY(new Vector3D(0, 10)), EPSILON);
    }

// center / following

    @Test
    public void testCenterMapsToViewportCenter() {
        Camera camera = new Camera(2.0, 200, 100);
        camera.setCenter(new Vector3D(500, -300));
        assertEquals(100.0, camera.worldToScreenX(new Vector3D(500, 0)), EPSILON);
        assertEquals(50.0, camera.worldToScreenY(new Vector3D(0, -300)), EPSILON);
        assertEquals(80.0, camera.worldToScreenX(new Vector3D(490, 0)), EPSILON);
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
        assertEquals(50.0 + 10 * 6.0, camera.worldToScreenX(new Vector3D(10, 0)), EPSILON);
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
        assertTrue(camera.isOnScreen(new Vector3D(0, 0), 0));
        assertTrue(camera.isOnScreen(new Vector3D(399, 299), 0));
        assertFalse(camera.isOnScreen(new Vector3D(410, 0), 0));
        assertTrue(camera.isOnScreen(new Vector3D(410, 0), 20));
        camera.setCenter(new Vector3D(1000, 0));
        assertFalse(camera.isOnScreen(new Vector3D(0, 0), 0));
    }

// rotation

    @Test
    public void testStartsLookingStraightDown() {
        Camera camera = new Camera(2.0, 200, 100);
        assertEquals(Camera.TOP_DOWN, camera.getElevation(), EPSILON);
        assertEquals(0.0, camera.getAzimuth(), EPSILON);
        // height above the ecliptic doesn't move a point on screen, it brings it nearer
        Vector3D above = new Vector3D(0, 0, 10);
        assertEquals(100.0, camera.worldToScreenX(above), EPSILON);
        assertEquals(50.0, camera.worldToScreenY(above), EPSILON);
        assertEquals(10.0, camera.depth(above), EPSILON);
    }

    @Test
    public void testEdgeOnView() {
        // from the ecliptic itself, looking along +y: north (+z) is up the screen, +y points away
        Camera camera = new Camera(2.0, 200, 100);
        camera.setRotation(0, 0);
        assertEquals(30.0, camera.worldToScreenY(new Vector3D(0, 0, 10)), EPSILON);
        assertEquals(120.0, camera.worldToScreenX(new Vector3D(10, 0, 0)), EPSILON);
        Vector3D behind = new Vector3D(0, 10, 0);
        assertEquals(100.0, camera.worldToScreenX(behind), EPSILON);
        assertEquals(50.0, camera.worldToScreenY(behind), EPSILON);
        assertEquals(-10.0, camera.depth(behind), EPSILON);
    }

    @Test
    public void testAzimuthTurnsTheView() {
        // swung a quarter turn round z, looking down: +y is to the right, +x is down the screen
        Camera camera = new Camera(2.0, 200, 100);
        camera.setRotation(Math.PI / 2, Camera.TOP_DOWN);
        assertEquals(120.0, camera.worldToScreenX(new Vector3D(0, 10)), EPSILON);
        assertEquals(70.0, camera.worldToScreenY(new Vector3D(10, 0)), EPSILON);
    }

    @Test
    public void testRotatesAroundTheCenter() {
        // whatever the angle, the center stays in the middle of the view and distances across it keep their scale
        Camera camera = new Camera(2.0, 200, 100);
        Vector3D center = new Vector3D(1e6, -2e6, 3e5);
        camera.setCenter(center);
        camera.setRotation(0.7, 0.3);
        assertEquals(100.0, camera.worldToScreenX(center), 1e-6);
        assertEquals(50.0, camera.worldToScreenY(center), 1e-6);
        Vector3D offset = new Vector3D(3, 4, 12);
        double dx = camera.worldToScreenX(center.add(offset)) - 100;
        double dy = camera.worldToScreenY(center.add(offset)) - 50;
        double depth = camera.depth(center.add(offset));
        // screen x, screen y and depth are an orthonormal split of the offset, scaled
        assertEquals(offset.magnitudeSquared(), (dx * dx + dy * dy) / 4 + depth * depth, 1e-6);
    }

    @Test
    public void testRotateByAndLimits() {
        Camera camera = new Camera(1.0, 100, 100);
        camera.rotateBy(0.5, -0.2);
        assertEquals(0.5, camera.getAzimuth(), EPSILON);
        assertEquals(Camera.TOP_DOWN - 0.2, camera.getElevation(), EPSILON);
        // the elevation stops at straight down and straight up; the azimuth wraps round
        camera.rotateBy(0, 10);
        assertEquals(Camera.TOP_DOWN, camera.getElevation(), EPSILON);
        camera.rotateBy(0, -10);
        assertEquals(-Camera.TOP_DOWN, camera.getElevation(), EPSILON);
        camera.setRotation(2 * Math.PI + 0.1, 0);
        assertEquals(0.1, camera.getAzimuth(), EPSILON);
        assertThrows(IllegalArgumentException.class, () -> camera.setRotation(Double.NaN, 0));
        camera.resetRotation();
        assertEquals(0.0, camera.getAzimuth(), EPSILON);
        assertEquals(Camera.TOP_DOWN, camera.getElevation(), EPSILON);
    }

    @Test
    public void testScreenDirection() {
        Camera camera = new Camera(1.0, 100, 100);
        double[] east = camera.screenDirection(Vector3D.UNIT_X);
        assertEquals(1.0, east[0], EPSILON);
        assertEquals(0.0, east[1], EPSILON);
        // screen y runs down
        assertEquals(-1.0, camera.screenDirection(Vector3D.UNIT_Y)[1], EPSILON);
        camera.setRotation(0, 0);
        assertEquals(-1.0, camera.screenDirection(Vector3D.UNIT_Z)[1], EPSILON);
    }
}
