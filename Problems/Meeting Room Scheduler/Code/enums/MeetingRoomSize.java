package enums;

public enum MeetingRoomSize {
    SMALL(5),
    MEDIUM(10),
    LARGE(20);

    private final int capacity;

    MeetingRoomSize(int capacity) {
        this.capacity = capacity;
    }

    public int getCapacity() {
        return capacity;
    }
}
