package demo

import org.junit.Test

class CarSpecTest {
    @Test
    void newCarIsNotMoving() {
        assert !new Car().moving
    }
}
