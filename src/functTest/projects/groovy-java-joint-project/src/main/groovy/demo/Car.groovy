package demo

class Car {
    final Engine engine = new Engine()

    void drive() {
        engine.start()
    }

    boolean isMoving() {
        engine.running
    }
}
