package code.entities;

import code.enums.ConnectionStatus;

public class BasicConnection implements Connection {
    private ConnectionStatus status;

    public BasicConnection() {
        this.status = ConnectionStatus.ACTIVE;
    }

    @Override
    public void execute(String query) {
        // Execute the command
    }

    @Override
    public void close() {
        this.status = ConnectionStatus.IDLE;
    }

    @Override
    public boolean isValid() {
        return status != ConnectionStatus.HALTED;
    }

}
