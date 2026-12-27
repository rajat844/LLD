public class Main {
    public static void main(String[] args) {
        User user = new User.UserBuilder()
                .setName("rajat")
                .setEmail("rajat230616@gmail.com")
                .setPhoneNumber("8447194089")
                .build();

        System.out.println(user.getName());
        System.out.println(user.getEmail());
        System.out.println(user.getPhoneNumber());
    }
}
