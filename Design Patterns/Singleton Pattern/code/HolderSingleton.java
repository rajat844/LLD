public class HolderSingleton {
    private static class Holder {
        private static final HolderSingleton INSTANCE = new HolderSingleton();
    }

    private HolderSingleton() {
    }

    public void print() {
        System.out.println("I am Holder Singleton");
    }

    public static HolderSingleton getInstance() {
        return Holder.INSTANCE;
    }
}
