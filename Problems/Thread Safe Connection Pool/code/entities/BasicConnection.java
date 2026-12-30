package entities;

import java.util.concurrent.atomic.AtomicReference;

import enums.ConnectionStatus;

public class BasicConnection implements Connection {
    private final AtomicReference<ConnectionStatus> status;

    public BasicConnection() {
        this.status = new AtomicReference<>(ConnectionStatus.ACTIVE);
    }

    @Override
    public void execute(String query) {
        if (status.get() == ConnectionStatus.HALTED) {
            throw new IllegalStateException("Cannot execute on a halted connection");
        }
        // Execute the command
    }

    @Override
    public void close() {
        this.status.set(ConnectionStatus.HALTED);
    }

    @Override
    public boolean isValid() {
        return status.get() != ConnectionStatus.HALTED;
    }

    public ConnectionStatus getStatus() {
        return status.get();
    }
}
