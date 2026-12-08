package demo;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EngineTest {
    @Test
    public void startsRunning() {
        Engine engine = new Engine();
        engine.start();
        assertTrue(engine.isRunning());
    }
}
