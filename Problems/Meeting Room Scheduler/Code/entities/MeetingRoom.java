package entities;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import enums.MeetingRoomSize;
import enums.MeetingRoomStatus;

public class MeetingRoom {
    private final UUID id;
    private final MeetingRoomSize size;
    private final Map<UUID, MeetingRoomSlot> bookedSlots;
    private MeetingRoomStatus status;

    public MeetingRoom(MeetingRoomSize size) {
        this.id = UUID.randomUUID();
        this.size = Objects.requireNonNull(size, "Room size cannot be null");
        this.bookedSlots = new HashMap<>();
        this.status = MeetingRoomStatus.AVAILABLE;
    }

    public UUID getId() {
        return id;
    }

    public MeetingRoomSize getSize() {
        return size;
    }

    public synchronized boolean isAvailable(LocalDateTime startTime, LocalDateTime endTime) {
        if (this.status != MeetingRoomStatus.AVAILABLE) {
            return false;
        }
        for (MeetingRoomSlot slot : bookedSlots.values()) {
            if (slot.overlaps(startTime, endTime)) {
                return false;
            }
        }
        return true;
    }

    public synchronized MeetingRoomSlot book(LocalDateTime startTime, LocalDateTime endTime) {
        if (!isAvailable(startTime, endTime)) {
            return null;
        }
        MeetingRoomSlot slot = new MeetingRoomSlot(startTime, endTime);
        bookedSlots.put(slot.getId(), slot);
        return slot;
    }

    public synchronized void cancel(UUID slotId) {
        if (slotId != null) {
            bookedSlots.remove(slotId);
        }
    }

    public synchronized MeetingRoomStatus getStatus() {
        return status;
    }

    public synchronized void changeStatus(MeetingRoomStatus status) {
        this.status = Objects.requireNonNull(status, "Status cannot be null");
    }

    public synchronized List<MeetingRoomSlot> getSchedule() {
        return new ArrayList<>(bookedSlots.values());
    }
}
