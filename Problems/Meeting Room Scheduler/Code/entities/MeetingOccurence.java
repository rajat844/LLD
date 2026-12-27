package entities;

import java.util.UUID;

public class MeetingOccurence {
    private UUID occurenceId;
    private MeetingRoom meetingRoom;
    private MeetingRoomSlot meetingRoomSlot;

    public MeetingOccurence(MeetingRoom meetingRoom, MeetingRoomSlot slot) {
        this.occurenceId = UUID.randomUUID();
        this.meetingRoom = meetingRoom;
        this.meetingRoomSlot = slot;
    }

    public UUID getOccurenceId() {
        return occurenceId;
    }

    public MeetingRoom getRoom() {
        return meetingRoom;
    }

    public MeetingRoomSlot getSlot() {
        return meetingRoomSlot;
    }

}
