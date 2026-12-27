package entities;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import enums.MeetingType;

public class Meeting {
    private final UUID id;
    private final Map<UUID, MeetingOccurrence> occurrences;
    private final Set<String> participants;
    private final MeetingType type;

    public Meeting(Set<String> participants, MeetingType type) {
        if (participants == null || participants.isEmpty()) {
            throw new IllegalArgumentException("Participants cannot be empty");
        }
        if (type == null) {
            throw new IllegalArgumentException("Meeting type cannot be null");
        }
        this.id = UUID.randomUUID();
        this.occurrences = new HashMap<>();
        this.participants = new HashSet<>(participants);
        this.type = type;
    }

    public UUID getId() {
        return id;
    }

    public MeetingType getType() {
        return type;
    }

    public synchronized List<MeetingOccurrence> getOccurrences() {
        return new ArrayList<>(occurrences.values());
    }

    public synchronized int getParticipantCount() {
        return participants.size();
    }

    public synchronized Set<String> getParticipants() {
        return new HashSet<>(participants);
    }

    public synchronized boolean hasParticipant(String userId) {
        return userId != null && participants.contains(userId);
    }

    public synchronized void addParticipant(String user) {
        if (user == null || user.isBlank()) {
            throw new IllegalArgumentException("Participant cannot be blank");
        }
        participants.add(user);
    }

    public synchronized void addOccurrence(MeetingOccurrence occurrence) {
        if (occurrence == null) {
            throw new IllegalArgumentException("Occurrence cannot be null");
        }
        occurrences.put(occurrence.getOccurrenceId(), occurrence);
    }

    public synchronized void removeOccurrence(UUID occurrenceId) {
        if (occurrenceId != null) {
            occurrences.remove(occurrenceId);
        }
    }

    public synchronized MeetingOccurrence findOccurrence(UUID occurrenceId) {
        return occurrenceId == null ? null : occurrences.get(occurrenceId);
    }

    public synchronized boolean hasOverlappingOccurrence(LocalDateTime startTime, LocalDateTime endTime) {
        for (MeetingOccurrence occ : occurrences.values()) {
            if (occ.getSlot().overlaps(startTime, endTime)) {
                return true;
            }
        }
        return false;
    }

    public synchronized boolean hasUpcomingOccurrence(LocalDateTime now) {
        for (MeetingOccurrence occ : occurrences.values()) {
            if (occ.getSlot().getStartTime().isAfter(now)) {
                return true;
            }
        }
        return false;
    }
}
