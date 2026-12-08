package demo;

/**
 * A Java test fixture used by the Groovy tests.
 */
public final class Cars {
    private Cars() {
    }

    public static Car driving() {
        Car car = new Car();
        car.drive();
        return car;
    }
}
