package repositories;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;

import entities.Meeting;
import enums.MeetingType;

public final class MeetingRepository {
    private final Map<UUID, Meeting> meetings = new HashMap<>();

    public void addMeeting(Meeting meeting) {
        meetings.put(meeting.getId(), meeting);
    }

    public Meeting findById(UUID meetingId) {
        if (meetings.containsKey(meetingId)) {
            return meetings.get(meetingId);
        }
        return null;
    }

    public void removeMeeting(UUID meetingId) {
        meetings.remove(meetingId);
    }
}