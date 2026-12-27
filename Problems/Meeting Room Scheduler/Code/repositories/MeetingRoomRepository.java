package repositories;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import entities.MeetingRoom;

public class MeetingRoomRepository {
    private Map<UUID, MeetingRoom> rooms;

    public MeetingRoomRepository() {
        this.rooms = new HashMap<>();
    }

    public void addMeetingRoom(MeetingRoom room) {
        rooms.put(room.getId(), room);
    }

    public void removeMeetingRoom(UUID id) {
        rooms.remove(id);
    }

    public MeetingRoom findById(UUID roomId) {
        if (rooms.containsKey(roomId))
            return rooms.get(roomId);

        return null;
    }

    public ArrayList<MeetingRoom> getAllMeetingRooms(int participantsCount) {
        ArrayList<MeetingRoom> res = new ArrayList<>();
        for (MeetingRoom room : rooms.values()) {
            if (room.getSize().getCapacity() >= participantsCount) {
                res.add(room);
            }
        }

        return res;
    }

}
