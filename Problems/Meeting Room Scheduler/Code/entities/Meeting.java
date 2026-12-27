package entities;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import enums.MeetingType;

public class Meeting {
    private UUID id;
    private HashMap<UUID, MeetingOccurence> occurences;
    private HashSet<String> particitpants;
    private MeetingType type;

    public Meeting(Set<String> participants, MeetingType type) {
        if (participants == null || participants.isEmpty())
            throw new IllegalArgumentException("Participants cant be empty");
        this.id = UUID.randomUUID();
        this.occurences = new HashMap<>();
        this.particitpants = new HashSet<>(participants);
        this.type = type;
    }

    public List<MeetingOccurence> getOccurences() {
        List<MeetingOccurence> curr = new ArrayList<>();
        curr.addAll(occurences.values());
        return curr;
    }

    public UUID getId() {
        return id;
    }

    public int getParticitpantCount() {
        return particitpants.size();
    }

    public HashSet<String> getParticipant() {
        return new HashSet<>(particitpants);
    }

    public void addParticipant(String user) {
        particitpants.add(user);
    }

    public MeetingType getType() {
        return type;
    }

    public void addOccurence(MeetingOccurence occurence) {
        occurences.put(occurence.getOccurenceId(), occurence);
    }

    public void removeOccurence(UUID occurenceId) {
        occurences.remove(occurenceId);
    }

    public MeetingOccurence findOccurence(UUID occurenceId) {
        if (occurences.containsKey(occurenceId))
            return occurences.get(occurenceId);
        return null;
    }

    public boolean hasOverlappingOccurence(LocalDateTime startTime, LocalDateTime endTime) {
        for (MeetingOccurence occ : occurences.values()) {
            if (occ.getSlot().overlaps(startTime, endTime)) {
                return true;
            }
        }
        return false;
    }

}
