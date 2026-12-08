package demo

class Car {
    final Engine engine = new Engine()

    void drive() {
        engine.start()
    }

    boolean isMoving() {
        engine.running
    }

    String describe(int speed) {
        String description = switch (speed) {
            case 0 -> 'parked'
            default -> 'driving'
        }
        description
    }
}
