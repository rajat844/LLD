package entities;

import java.time.LocalDateTime;
import java.util.UUID;

public class MeetingRoomSlot {
    private final UUID id;
    private final LocalDateTime startTime;
    private final LocalDateTime endTime;

    public MeetingRoomSlot(LocalDateTime startTime, LocalDateTime endTime) {
        if (startTime == null || endTime == null || !startTime.isBefore(endTime)) {
            throw new IllegalArgumentException("Invalid slot time range");
        }
        this.id = UUID.randomUUID();
        this.startTime = startTime;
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
        if (requestedStart == null || requestedEnd == null || !requestedStart.isBefore(requestedEnd)) {
            throw new IllegalArgumentException("Invalid requested time range");
        }
        return startTime.isBefore(requestedEnd) && endTime.isAfter(requestedStart);
    }
}
