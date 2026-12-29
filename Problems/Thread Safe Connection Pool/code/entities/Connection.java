package code.entities;

public interface Connection {
    void execute(String query);
    void close();
    boolean isValid();
}

