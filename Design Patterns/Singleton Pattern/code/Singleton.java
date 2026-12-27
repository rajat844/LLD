public class Singleton {
    private static Singleton INSTANCE;

    private Singleton() {
    }

    public void print() {
        System.out.println("I am Singleton");
    }

    public static Singleton getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new Singleton();
        }
        return INSTANCE;
    }
}