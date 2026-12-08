package demo

import org.junit.Test

class CarTest {
    @Test
    void drivingCarIsMoving() {
        assert Cars.driving().moving
    }
}
