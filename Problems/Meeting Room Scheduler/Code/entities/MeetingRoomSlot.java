package entities;

import java.time.LocalDateTime;
import java.util.UUID;

public class MeetingRoomSlot {
    private UUID id;
    private LocalDateTime startTime;
    private LocalDateTime endTime;

    public MeetingRoomSlot(LocalDateTime starTime, LocalDateTime endTime) {
        this.id = UUID.randomUUID();
        this.startTime = starTime;
        this.endTime = endTime;
    }

    public UUID getId() {
        return id;
    }

    public LocalDateTime getStartTime() {
        return this.startTime;
    }

    public LocalDateTime getEndTime() {
        return this.endTime;
    }

    public boolean overlaps(LocalDateTime requestedStart, LocalDateTime requestedEnd) {
        return startTime.isBefore(requestedEnd) && endTime.isAfter(requestedStart);
    }
}
