package services;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import entities.Meeting;
import entities.MeetingOccurrence;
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
    private record WorkingHours(LocalTime start, LocalTime end) {}

    private final MeetingRepository meetingRepository;
    private final MeetingRoomRepository meetingRoomRepository;
    private final RoomSelectionStrategy strategy;

    private volatile WorkingHours workingHours;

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
        this.workingHours = new WorkingHours(LocalTime.of(9, 0), LocalTime.of(18, 0));
    }

    public void configureWorkingHours(LocalTime startTime, LocalTime endTime) {
        if (startTime == null || endTime == null || !startTime.isBefore(endTime)) {
            throw new IllegalArgumentException("Working hours start must be strictly before end");
        }
        this.workingHours = new WorkingHours(startTime, endTime);
    }

    public MeetingRoom addMeetingRoom(MeetingRoomSize size) {
        MeetingRoom room = new MeetingRoom(size);
        meetingRoomRepository.addMeetingRoom(room);
        return room;
    }

    public void removeMeetingRoom(UUID roomId) {
        MeetingRoom room = meetingRoomRepository.findById(roomId);
        if (room == null) {
            throw new IllegalArgumentException("Meeting room doesn't exist");
        }
        synchronized (room) {
            if (!room.getSchedule().isEmpty()) {
                throw new IllegalStateException("Cannot remove meeting room with active bookings");
            }
            room.changeStatus(MeetingRoomStatus.UNDER_MAINTENANCE);
            meetingRoomRepository.removeMeetingRoom(roomId);
        }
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

    public boolean addMeetingOccurrence(UUID meetingId, LocalDateTime startTime, LocalDateTime endTime) {
        if (startTime == null || endTime == null || !startTime.isBefore(endTime)) {
            throw new IllegalArgumentException("Invalid time range");
        }
        Meeting meeting = meetingRepository.findById(meetingId);
        if (meeting == null) {
            throw new IllegalArgumentException("Meeting doesn't exist");
        }

        synchronized (meeting) {
            if (meeting.getType() == MeetingType.ONE_TIME && !meeting.getOccurrences().isEmpty()) {
                throw new IllegalStateException("One-time meeting already has an occurrence");
            }
            if (meeting.hasOverlappingOccurrence(startTime, endTime)) {
                return false;
            }

            int participantsCount = meeting.getParticipantCount();
            MeetingOccurrence occurrence = bookSingleOccurrence(participantsCount, startTime, endTime);
            if (occurrence == null) {
                return false;
            }
            meeting.addOccurrence(occurrence);
            return true;
        }
    }

    public boolean addRecurringMeetingOccurrences(UUID meetingId, LocalDateTime startTime, LocalDateTime endTime,
            int days) {
        if (days < 1 || days > 7) {
            throw new IllegalArgumentException("Days must be between 1 and 7");
        }
        if (startTime == null || endTime == null || !startTime.isBefore(endTime)) {
            throw new IllegalArgumentException("Invalid time range");
        }
        Meeting meeting = meetingRepository.findById(meetingId);
        if (meeting == null) {
            throw new IllegalArgumentException("Meeting doesn't exist");
        }
        if (meeting.getType() != MeetingType.RECURRING) {
            throw new IllegalArgumentException("Meeting is not recurring");
        }

        synchronized (meeting) {
            int participantsCount = meeting.getParticipantCount();
            List<MeetingOccurrence> booked = new ArrayList<>();

            for (int i = 0; i < days; i++) {
                LocalDateTime occStart = startTime.plusDays(i);
                LocalDateTime occEnd = endTime.plusDays(i);

                if (meeting.hasOverlappingOccurrence(occStart, occEnd)) {
                    rollbackBookedOccurrences(booked);
                    return false;
                }

                MeetingOccurrence occurrence = bookSingleOccurrence(participantsCount, occStart, occEnd);
                if (occurrence == null) {
                    rollbackBookedOccurrences(booked);
                    return false;
                }
                booked.add(occurrence);
            }

            for (MeetingOccurrence occ : booked) {
                meeting.addOccurrence(occ);
            }
            return true;
        }
    }

    private void rollbackBookedOccurrences(List<MeetingOccurrence> booked) {
        for (MeetingOccurrence prev : booked) {
            prev.getRoom().cancel(prev.getSlot().getId());
        }
    }

    private MeetingOccurrence bookSingleOccurrence(int participantsCount, LocalDateTime startTime,
            LocalDateTime endTime) {
        if (!isWithinWorkingHours(startTime, endTime)) {
            return null;
        }

        List<MeetingRoom> available = new ArrayList<>();
        for (MeetingRoom room : meetingRoomRepository.getAllMeetingRooms(participantsCount)) {
            if (room.isAvailable(startTime, endTime)) {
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
                return new MeetingOccurrence(chosen, slot);
            }
            available.remove(chosen);
        }

        return null;
    }

    private boolean isWithinWorkingHours(LocalDateTime startTime, LocalDateTime endTime) {
        if (!startTime.toLocalDate().equals(endTime.toLocalDate())) {
            return false;
        }
        WorkingHours hours = this.workingHours;
        LocalTime start = startTime.toLocalTime();
        LocalTime end = endTime.toLocalTime();
        return !start.isBefore(hours.start()) && !end.isAfter(hours.end());
    }

    public void removeMeeting(UUID meetingId, String requesterId) {
        if (requesterId == null || requesterId.isBlank()) {
            throw new IllegalArgumentException("Requester ID cannot be blank");
        }
        Meeting meeting = meetingRepository.findById(meetingId);
        if (meeting == null) {
            return;
        }
        synchronized (meeting) {
            if (!meeting.hasParticipant(requesterId)) {
                throw new SecurityException("Only meeting participants can cancel this meeting");
            }
            for (MeetingOccurrence occ : meeting.getOccurrences()) {
                occ.getRoom().cancel(occ.getSlot().getId());
                meeting.removeOccurrence(occ.getOccurrenceId());
            }
            meetingRepository.removeMeeting(meetingId);
        }
    }

    public void removeMeetingOccurrence(UUID meetingId, UUID occurrenceId, String requesterId) {
        if (requesterId == null || requesterId.isBlank()) {
            throw new IllegalArgumentException("Requester ID cannot be blank");
        }
        Meeting meeting = meetingRepository.findById(meetingId);
        if (meeting == null) {
            return;
        }
        synchronized (meeting) {
            if (!meeting.hasParticipant(requesterId)) {
                throw new SecurityException("Only meeting participants can cancel an occurrence");
            }
            MeetingOccurrence occ = meeting.findOccurrence(occurrenceId);
            if (occ != null) {
                occ.getRoom().cancel(occ.getSlot().getId());
                meeting.removeOccurrence(occurrenceId);
            }
        }
    }

    public List<MeetingRoomSlot> getRoomSchedule(UUID roomId) {
        MeetingRoom room = meetingRoomRepository.findById(roomId);
        if (room == null) {
            throw new IllegalArgumentException("Meeting room doesn't exist");
        }
        return room.getSchedule();
    }

    public List<Meeting> getUserUpcomingMeetings(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("User ID cannot be blank");
        }
        return meetingRepository.findUpcomingByParticipant(userId, LocalDateTime.now());
    }
}
