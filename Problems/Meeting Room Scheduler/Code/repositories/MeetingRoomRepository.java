package repositories;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import entities.MeetingRoom;

public class MeetingRoomRepository {
    private final Map<UUID, MeetingRoom> rooms;

    public MeetingRoomRepository() {
        this.rooms = new ConcurrentHashMap<>();
    }

    public void addMeetingRoom(MeetingRoom room) {
        Objects.requireNonNull(room, "Room cannot be null");
        rooms.put(room.getId(), room);
    }

    public void removeMeetingRoom(UUID id) {
        if (id != null) {
            rooms.remove(id);
        }
    }

    public MeetingRoom findById(UUID roomId) {
        return roomId == null ? null : rooms.get(roomId);
    }

    public List<MeetingRoom> getAllMeetingRooms(int participantsCount) {
        List<MeetingRoom> res = new ArrayList<>();
        for (MeetingRoom room : rooms.values()) {
            if (room.getSize().getCapacity() >= participantsCount) {
                res.add(room);
            }
        }
        return res;
    }
}
