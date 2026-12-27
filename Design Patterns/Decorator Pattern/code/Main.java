public class Main {
    public static void main(String[] args) {
        Coffee myCoffee = new MilkDecorator(new SugarDecorator(new BasicCoffee()).coffee);

        System.out.println(myCoffee.getDescription() + ".");
        System.out.println(myCoffee.cost());
    }
}
