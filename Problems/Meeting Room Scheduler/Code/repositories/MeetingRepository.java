package repositories;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import entities.Meeting;

public final class MeetingRepository {
    private final Map<UUID, Meeting> meetings = new ConcurrentHashMap<>();

    public void addMeeting(Meeting meeting) {
        Objects.requireNonNull(meeting, "Meeting cannot be null");
        meetings.put(meeting.getId(), meeting);
    }

    public Meeting findById(UUID meetingId) {
        return meetingId == null ? null : meetings.get(meetingId);
    }

    public void removeMeeting(UUID meetingId) {
        if (meetingId != null) {
            meetings.remove(meetingId);
        }
    }

    public List<Meeting> findUpcomingByParticipant(String userId, LocalDateTime now) {
        if (userId == null || userId.isBlank() || now == null) {
            return List.of();
        }
        List<Meeting> upcoming = new ArrayList<>();
        for (Meeting meeting : meetings.values()) {
            if (meeting.hasParticipant(userId) && meeting.hasUpcomingOccurrence(now)) {
                upcoming.add(meeting);
            }
        }
        return upcoming;
    }
}
