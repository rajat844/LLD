package services;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import entities.Meeting;
import entities.MeetingOccurence;
import entities.MeetingRoom;
import entities.MeetingRoomSlot;
import enums.MeetingRoomSize;
import enums.MeetingRoomStatus;
import enums.MeetingType;
import repositories.MeetingRepository;
import repositories.MeetingRoomRepository;
import strategies.AssignMeetingRoomBySize;
import strategies.RoomSelectionStrategy;

public class MeetingRoomScheduler {
    private final MeetingRepository meetingRepository;
    private final MeetingRoomRepository meetingRoomRepository;
    private final RoomSelectionStrategy strategy;

    private LocalTime workingHoursStart;
    private LocalTime workingHoursEnd;

    public MeetingRoomScheduler() {
        this(new MeetingRepository(), new MeetingRoomRepository(), new AssignMeetingRoomBySize());
    }

    public MeetingRoomScheduler(RoomSelectionStrategy strategy) {
        this(new MeetingRepository(), new MeetingRoomRepository(), strategy);
    }

    public MeetingRoomScheduler(
            MeetingRepository meetingRepository,
            MeetingRoomRepository meetingRoomRepository,
            RoomSelectionStrategy strategy) {
        this.meetingRepository = Objects.requireNonNull(meetingRepository, "meetingRepository cannot be null");
        this.meetingRoomRepository = Objects.requireNonNull(meetingRoomRepository,
                "meetingRoomRepository cannot be null");
        this.strategy = Objects.requireNonNull(strategy, "strategy cannot be null");
        this.workingHoursStart = LocalTime.of(9, 0);
        this.workingHoursEnd = LocalTime.of(18, 0);
    }

    public void configureWorkingHours(LocalTime startTime, LocalTime endTime) {
        if (startTime.isAfter(endTime)) {
            throw new IllegalArgumentException("End Time cant be smaller Than Start Time");
        }

        this.workingHoursStart = startTime;
        this.workingHoursEnd = endTime;
    }

    public MeetingRoom addMeetingRoom(MeetingRoomSize size) {
        MeetingRoom room = new MeetingRoom(size);
        meetingRoomRepository.addMeetingRoom(room);
        return room;
    }

    public void removeMeetingRoom(UUID roomId) {
        meetingRoomRepository.removeMeetingRoom(roomId);
    }

    public void changeRoomAvailability(UUID roomId, MeetingRoomStatus status) {
        MeetingRoom room = meetingRoomRepository.findById(roomId);
        if (room == null) {
            throw new IllegalArgumentException("Meeting room doesn't exist");
        }
        room.changeStatus(status);
    }

    public Meeting createMeeting(Set<String> participants, MeetingType type) {
        Meeting meeting = new Meeting(participants, type);
        meetingRepository.addMeeting(meeting);
        return meeting;
    }

    public boolean addMeetingOccurence(UUID meetingId, LocalDateTime startTime, LocalDateTime endTime) {
        if (startTime == null || endTime == null || !startTime.isBefore(endTime)) {
            throw new IllegalArgumentException("Invalid time range");
        }
        Meeting meeting = meetingRepository.findById(meetingId);
        if (meeting == null) {
            throw new IllegalArgumentException("Meeting doesn't exist");
        }
        if (meeting.getType() == MeetingType.ONE_TIME && !meeting.getOccurences().isEmpty()) {
            throw new IllegalStateException("One-time meeting already has an occurrence");
        }

        if (meeting.hasOverlappingOccurence(startTime, endTime)) {
            return false;
        }

        int participantsCount = meeting.getParticitpantCount();
        MeetingOccurence occurence = bookSingleOccurence(participantsCount, startTime, endTime);
        if (occurence == null)
            return false;

        meeting.addOccurence(occurence);
        return true;
    }

    public boolean addRecurringMeetingOccurences(UUID meetingId, LocalDateTime startTime, LocalDateTime endTime,
            int days) {
        if (days < 1 || days > 7) {
            throw new IllegalArgumentException("Days must be between 1 and 7");

        }
        if (startTime == null || endTime == null || !startTime.isBefore(endTime)) {
            throw new IllegalArgumentException("Invalid time range");
        }
        Meeting meeting = meetingRepository.findById(meetingId);
        if (meeting == null || meeting.getType() != MeetingType.RECURRING) {
            throw new IllegalArgumentException("Meeting doesn't exist");
        }

        int participantsCount = meeting.getParticitpantCount();
        List<MeetingOccurence> booked = new ArrayList<>();

        for (int i = 0; i < days; i++) {
            LocalDateTime occStart = startTime.plusDays(i);
            LocalDateTime occEnd = endTime.plusDays(i);

            if (meeting.hasOverlappingOccurence(occStart, occEnd)) {
                for (MeetingOccurence prev : booked) {
                    prev.getRoom().cancel(prev.getSlot().getId());
                }
                return false;
            }

            MeetingOccurence occurence = bookSingleOccurence(participantsCount, occStart, occEnd);
            if (occurence == null) {
                for (MeetingOccurence prev : booked) {
                    prev.getRoom().cancel(prev.getSlot().getId());
                }
                return false;
            }
            booked.add(occurence);
        }

        for (MeetingOccurence occ : booked) {
            meeting.addOccurence(occ);
        }

        return true;
    }

    private MeetingOccurence bookSingleOccurence(int participantsCount, LocalDateTime startTime,
            LocalDateTime endTime) {
        if (!isWithinWorkingHours(startTime, endTime))
            return null;

        List<MeetingRoom> available = new ArrayList<>();
        for (MeetingRoom room : meetingRoomRepository.getAllMeetingRooms(participantsCount)) {
            if (room.getStatus() == MeetingRoomStatus.AVAILABLE && room.isAvailable(startTime, endTime)) {
                available.add(room);
            }
        }

        while (!available.isEmpty()) {
            MeetingRoom chosen;
            try {
                chosen = strategy.assignMeetingRoom(available, participantsCount);
            } catch (IllegalStateException e) {
                return null;
            }
            MeetingRoomSlot slot = chosen.book(startTime, endTime);
            if (slot != null) {
                return new MeetingOccurence(chosen, slot);
            }
            available.remove(chosen);
        }

        return null;
    }

    private boolean isWithinWorkingHours(LocalDateTime startTime, LocalDateTime endTime) {
        if (!startTime.toLocalDate().equals(endTime.toLocalDate())) {
            return false;
        }
        LocalTime start = startTime.toLocalTime();
        LocalTime end = endTime.toLocalTime();
        return !start.isBefore(workingHoursStart) && !end.isAfter(workingHoursEnd);
    }

    public void removeMeeting(UUID meetingId) {
        Meeting meeting = meetingRepository.findById(meetingId);
        if (meeting == null) {
            return;
        }
        for (MeetingOccurence occ : meeting.getOccurences()) {
            occ.getRoom().cancel(occ.getSlot().getId());
        }
        meetingRepository.removeMeeting(meetingId);
    }

    public void removeMeetingOccurence(UUID meetingId, UUID occurenceId) {
        Meeting meeting = meetingRepository.findById(meetingId);
        if (meeting == null) {
            return;
        }
        MeetingOccurence occ = meeting.findOccurence(occurenceId);
        if (occ != null) {
            occ.getRoom().cancel(occ.getSlot().getId());
        }
        meeting.removeOccurence(occurenceId);
    }

    public List<MeetingRoomSlot> getRoomSchedule(UUID roomId) {
        MeetingRoom room = meetingRoomRepository.findById(roomId);
        if (room == null) {
            throw new IllegalArgumentException("Meeting room doesn't exist");
        }
        return room.getSchedule();
    }
}
