# Meeting Room Scheduler

## Requirements

1. System allows adding meeting rooms, marking them unavailable and configure working hours.
2. User can schedule the recurring meeting(at most for 1 week) or one time meeting based on availability of meeting rooms and their capacity.
3. System will retrieve the schedule of each meeting room.
4. User can cancel the meeting they booked or participating. For recurring meeting user can cancel all meetings or just some of them.
5. System wont allow users to book the meeting outside working hours.

## Non Functional Requirements

1. Simultaneous booking requests must only result one successful booking.
2. System will be open to add new room assignment strategies.

## Entities

1. RoomStatus
2. MeetingType
3. MeetingRoomSize
4. MeetingRoom
5. MeetingRoomSlots
6. Meeting
7. Meeting Occuerence
8. RoomAssignmentStrategy
9. MeetingRoomRepository
10. MeetingRepository
11. MeetingRoomScheduler
12. User
