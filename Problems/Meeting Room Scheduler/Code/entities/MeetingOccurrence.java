package entities;

import java.util.Objects;
import java.util.UUID;

public class MeetingOccurrence {
    private final UUID occurrenceId;
    private final MeetingRoom meetingRoom;
    private final MeetingRoomSlot meetingRoomSlot;

    public MeetingOccurrence(MeetingRoom meetingRoom, MeetingRoomSlot slot) {
        this.occurrenceId = UUID.randomUUID();
        this.meetingRoom = Objects.requireNonNull(meetingRoom, "Meeting room cannot be null");
        this.meetingRoomSlot = Objects.requireNonNull(slot, "Meeting room slot cannot be null");
    }

    public UUID getOccurrenceId() {
        return occurrenceId;
    }

    public MeetingRoom getRoom() {
        return meetingRoom;
    }

    public MeetingRoomSlot getSlot() {
        return meetingRoomSlot;
    }
}
