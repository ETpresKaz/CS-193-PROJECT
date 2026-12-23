import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * HohmannTransferTest
 * JUnit 5 tests for HohmannTransfer
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-10
 */
public class HohmannTransferTest {

    private static final double MU = Constants.GRAVITATIONAL_CONSTANT * Constants.EARTH_MASS;
    private static final double LEO = Constants.EARTH_RADIUS + 400_000;
    private static final double GEO = Constants.EARTH_RADIUS + 35_786_000;

    @Test
    public void leoToGeoTextbookNumbersTest() {
        // textbook values: about 2.4 km/s + 1.46 km/s, about 5.3 hours
        HohmannTransfer transfer = new HohmannTransfer(MU, LEO, GEO);
        assertEquals(2399.4, transfer.getDepartureDeltaV(), 0.1);
        assertEquals(1457.2, transfer.getArrivalDeltaV(), 0.1);
        assertEquals(3856.6, transfer.getTotalDeltaV(), 0.1);
        assertEquals(5.289, transfer.getTransferTime() / 3600, 0.001);
        assertEquals((LEO + GEO) / 2, transfer.getTransferSemiMajorAxis(), 1e-6);
        assertEquals(LEO, transfer.getStartRadius());
        assertEquals(GEO, transfer.getTargetRadius());
    }

    @Test
    public void downwardTransferIsRetrogradeTest() {
        HohmannTransfer up = new HohmannTransfer(MU, LEO, GEO);
        HohmannTransfer down = new HohmannTransfer(MU, GEO, LEO);
        assertTrue(down.getDepartureDeltaV() < 0);
        assertTrue(down.getArrivalDeltaV() < 0);
        // going down is the reverse of going up
        assertEquals(-up.getArrivalDeltaV(), down.getDepartureDeltaV(), 1e-9);
        assertEquals(-up.getDepartureDeltaV(), down.getArrivalDeltaV(), 1e-9);
        assertEquals(up.getTotalDeltaV(), down.getTotalDeltaV(), 1e-9);
        assertEquals(up.getTransferTime(), down.getTransferTime(), 1e-9);
    }

    @Test
    public void sameOrbitNeedsNoBurnTest() {
        HohmannTransfer transfer = new HohmannTransfer(MU, LEO, LEO);
        assertEquals(0.0, transfer.getTotalDeltaV(), 1e-9);
        // half of a full orbit
        assertEquals(Math.PI * Math.sqrt(Math.pow(LEO, 3) / MU), transfer.getTransferTime(), 1e-9);
    }

    @Test
    public void departureFromCurrentSpeedTest() {
        HohmannTransfer transfer = new HohmannTransfer(MU, LEO, GEO);
        double circular = HohmannTransfer.circularSpeed(MU, LEO);
        assertEquals(transfer.getDepartureDeltaV(), transfer.departureDeltaVFrom(circular), 1e-9);
        // already 100 m/s faster than circular, so the burn is 100 m/s smaller
        assertEquals(transfer.getDepartureDeltaV() - 100, transfer.departureDeltaVFrom(circular + 100), 1e-9);
    }

    @Test
    public void fromCurrentOrbitTest() {
        Simulation simulation = Scenarios.lowOrbit(0.1);
        HohmannTransfer transfer = HohmannTransfer.fromCurrentOrbit(simulation.getShip(), simulation.getBody("Earth"), GEO);
        assertEquals(LEO, transfer.getStartRadius(), 1e-3);
        assertEquals(2399.4, transfer.getDepartureDeltaV(), 0.1);
    }

    @Test
    public void flyTransferInSimulationTest() {
        // apply both burns instantly in the real simulator and check the ship ends up circular at the target
        Simulation simulation = Scenarios.lowOrbit(1.0);
        Spacecraft ship = simulation.getShip();
        CelestialBody earth = simulation.getBody("Earth");
        double target = Constants.EARTH_RADIUS + 10_000_000;
        HohmannTransfer transfer = HohmannTransfer.fromCurrentOrbit(ship, earth, target);

        burnPrograde(ship, earth, transfer.departureDeltaVFrom(ship.getVelocity().subtract(earth.getVelocity()).magnitude()));
        OrbitalElements transferOrbit = OrbitalElements.of(ship, earth);
        assertEquals(target, transferOrbit.getApoapsis(), 1.0);

        simulation.start();
        int steps = (int) Math.round(transfer.getTransferTime());
        for (int i = 0; i < steps; i++) {
            simulation.update();
        }
        double radius = ship.getPosition().distanceTo(earth.getPosition());
        assertEquals(target, radius, 0.001 * target, "Ship should arrive at the target radius");

        burnPrograde(ship, earth, transfer.getArrivalDeltaV());
        OrbitalElements finalOrbit = OrbitalElements.of(ship, earth);
        assertEquals(0.0, finalOrbit.getEccentricity(), 0.001, "Orbit should be circular after burn 2");
        assertEquals(target, finalOrbit.getSemiMajorAxis(), 0.001 * target);
    }

    @Test
    public void invalidArgumentsTest() {
        assertThrows(IllegalArgumentException.class, () -> new HohmannTransfer(0, LEO, GEO));
        assertThrows(IllegalArgumentException.class, () -> new HohmannTransfer(MU, 0, GEO));
        assertThrows(IllegalArgumentException.class, () -> new HohmannTransfer(MU, LEO, -1));
        assertThrows(IllegalArgumentException.class, () -> HohmannTransfer.circularSpeed(MU, 0));
    }

    private void burnPrograde(Spacecraft ship, Body central, double deltaV) {
        Vector3D relative = ship.getVelocity().subtract(central.getVelocity());
        ship.setVelocity(ship.getVelocity().add(relative.normalize().scale(deltaV)));
    }
}
