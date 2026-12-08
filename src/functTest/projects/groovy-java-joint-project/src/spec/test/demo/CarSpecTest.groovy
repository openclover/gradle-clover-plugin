package demo

import org.junit.Test

class CarSpecTest {
    @Test
    void newCarIsNotMoving() {
        assert !new Car().moving
    }

    @Test
    void anyOtherSpeedIsDriving() {
        assert new Car().describe(50) == 'driving'
    }
}
