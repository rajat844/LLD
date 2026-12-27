package entities;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import enums.MeetingRoomSize;
import enums.MeetingRoomStatus;

public class MeetingRoom {
    private UUID id;
    private final MeetingRoomSize size;
    private HashMap<UUID, MeetingRoomSlot> bookedSlots;
    private MeetingRoomStatus status;

    public MeetingRoom(MeetingRoomSize size) {
        this.id = UUID.randomUUID();
        this.size = size;
        this.bookedSlots = new HashMap<>();
        status = MeetingRoomStatus.AVAILABLE;
    }

    public UUID getId() {
        return id;
    }

    public MeetingRoomSize getSize() {
        return size;
    }

    public synchronized boolean isAvailable(LocalDateTime starTime, LocalDateTime endTime) {
        for (UUID slotID : bookedSlots.keySet()) {
            if (bookedSlots.get(slotID).overlaps(starTime, endTime)) {
                return false;
            }
        }
        return true;
    }

    public synchronized MeetingRoomSlot book(LocalDateTime startTime, LocalDateTime endTime) {
        if (!isAvailable(startTime, endTime))
            return null;
        MeetingRoomSlot slot = new MeetingRoomSlot(startTime, endTime);
        bookedSlots.put(slot.getId(), slot);
        return slot;
    }

    public void cancel(UUID slotId) {
        bookedSlots.remove(slotId);
    }

    public MeetingRoomStatus getStatus() {
        return status;
    }

    public void changeStatus(MeetingRoomStatus status) {
        this.status = status;
    }

    public List<MeetingRoomSlot> getSchedule() {
        List<MeetingRoomSlot> schedule = new ArrayList<>();
        schedule.addAll(bookedSlots.values());

        return schedule;
    }
}
