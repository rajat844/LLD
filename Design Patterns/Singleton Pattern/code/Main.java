public class Main {
    public static void main(String[] args) {
        Singleton singleton = Singleton.getInstance();
        HolderSingleton holderSingleton = HolderSingleton.getInstance();

        singleton.print();
        holderSingleton.print();
    }

}
