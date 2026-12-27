import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import entities.Meeting;
import entities.MeetingOccurrence;
import entities.MeetingRoom;
import entities.MeetingRoomSlot;
import enums.MeetingRoomSize;
import enums.MeetingRoomStatus;
import enums.MeetingType;
import services.MeetingRoomScheduler;
import strategies.RoomSelectionStrategy;

public class Main {
    private static final LocalDate BASE_DATE = LocalDate.now().plusDays(7);

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        runTest("1. Room management, maintenance lock & active-booking delete guard", Main::testRoomManagementAndStatus);
        runTest("2. One-time meeting & best-fit room capacity", Main::testOneTimeMeetingAndCapacity);
        runTest("3. Working hours enforcement & validation", Main::testWorkingHoursEnforcement);
        runTest("4. Overlap detection & adjacent slots", Main::testOverlapDetectionAndAdjacentSlots);
        runTest("5. Same meeting cannot overlap itself across rooms", Main::testSameMeetingOverlapAcrossRooms);
        runTest("6. Recurring meeting (up to 7 days) & clear validation errors", Main::testRecurringMeetingAndValidation);
        runTest("7. Recurring meeting rollback on partial conflict", Main::testRecurringMeetingRollback);
        runTest("8. Cancel single occurrence (participant allowed, outsider denied)", Main::testCancelOccurrenceAndPermissions);
        runTest("9. Cancel full meeting (participant allowed, outsider denied)", Main::testCancelMeetingAndPermissions);
        runTest("10. User upcoming meetings query (excludes past & other users)", Main::testUserUpcomingMeetings);
        runTest("11. Input validation & defensive entity constructors", Main::testInputValidationAndDefensiveConstructors);
        runTest("12. Concurrent booking across rooms allows only one winner", Main::testConcurrentBooking);
        runTest("13. Concurrent booking on same ONE_TIME meeting allows only one occurrence", Main::testConcurrentSameMeeting);
        runTest("14. Multi-threaded stress test (book, cancel, schedule, maintenance, working hours)", Main::testConcurrencyStress);
        runTest("15. Custom RoomSelectionStrategy injection", Main::testCustomStrategy);

        System.out.println("\n==========================================");
        System.out.printf("SUMMARY: %d passed, %d failed (total %d)%n", passed, failed, passed + failed);
        System.out.println("==========================================");

        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void testRoomManagementAndStatus() {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        MeetingRoom small = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);
        MeetingRoom large = scheduler.addMeetingRoom(MeetingRoomSize.LARGE);

        assertTrue(small != null && small.getId() != null, "Added room should have an ID");
        assertEquals(MeetingRoomStatus.AVAILABLE, small.getStatus(), "New room should be AVAILABLE");

        Meeting m1 = scheduler.createMeeting(Set.of("alice", "bob"), MeetingType.ONE_TIME);
        scheduler.changeRoomAvailability(small.getId(), MeetingRoomStatus.UNDER_MAINTENANCE);
        scheduler.changeRoomAvailability(large.getId(), MeetingRoomStatus.UNDER_MAINTENANCE);

        assertNull(small.book(at(0, 10, 0), at(0, 11, 0)),
                "Direct MeetingRoom.book() must reject when room is UNDER_MAINTENANCE");
        assertFalse(
                scheduler.addMeetingOccurrence(m1.getId(), at(0, 10, 0), at(0, 11, 0)),
                "Booking must fail when all rooms are under maintenance");

        scheduler.changeRoomAvailability(small.getId(), MeetingRoomStatus.AVAILABLE);
        assertTrue(
                scheduler.addMeetingOccurrence(m1.getId(), at(0, 10, 0), at(0, 11, 0)),
                "Booking must succeed once room becomes AVAILABLE again");

        assertThrows(IllegalStateException.class,
                () -> scheduler.removeMeetingRoom(small.getId()),
                "Removing a room with active bookings must throw IllegalStateException");

        scheduler.removeMeeting(m1.getId(), "alice");
        scheduler.removeMeetingRoom(small.getId());
        scheduler.removeMeetingRoom(large.getId());

        Meeting m2 = scheduler.createMeeting(Set.of("carol"), MeetingType.ONE_TIME);
        assertFalse(
                scheduler.addMeetingOccurrence(m2.getId(), at(0, 12, 0), at(0, 13, 0)),
                "Booking must fail when all rooms have been removed");
    }

    private static void testOneTimeMeetingAndCapacity() {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        scheduler.addMeetingRoom(MeetingRoomSize.SMALL);
        MeetingRoom large = scheduler.addMeetingRoom(MeetingRoomSize.LARGE);

        Meeting smallMeeting = scheduler.createMeeting(Set.of("u1", "u2", "u3"), MeetingType.ONE_TIME);
        assertTrue(
                scheduler.addMeetingOccurrence(smallMeeting.getId(), at(0, 10, 0), at(0, 11, 0)),
                "3-person meeting should book successfully");
        assertEquals(1, smallMeeting.getOccurrences().size(), "Meeting should have 1 occurrence");

        Meeting largeMeeting = scheduler.createMeeting(participants(15), MeetingType.ONE_TIME);
        assertTrue(
                scheduler.addMeetingOccurrence(largeMeeting.getId(), at(0, 10, 0), at(0, 11, 0)),
                "15-person meeting should fit in LARGE room because 3-person meeting took SMALL");
        assertEquals(1, scheduler.getRoomSchedule(large.getId()).size(),
                "LARGE room should have 1 booked slot");

        Meeting tooBig = scheduler.createMeeting(participants(25), MeetingType.ONE_TIME);
        assertFalse(
                scheduler.addMeetingOccurrence(tooBig.getId(), at(0, 14, 0), at(0, 15, 0)),
                "25-person meeting exceeds max room size (20) and must fail");

        assertThrows(IllegalStateException.class,
                () -> scheduler.addMeetingOccurrence(smallMeeting.getId(), at(0, 15, 0), at(0, 16, 0)),
                "ONE_TIME meeting should reject adding a second occurrence");
    }

    private static void testWorkingHoursEnforcement() {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

        Meeting m1 = scheduler.createMeeting(Set.of("u1"), MeetingType.ONE_TIME);
        assertFalse(
                scheduler.addMeetingOccurrence(m1.getId(), at(0, 8, 30), at(0, 9, 30)),
                "Meeting starting before 09:00 must be rejected");
        assertFalse(
                scheduler.addMeetingOccurrence(m1.getId(), at(0, 17, 30), at(0, 18, 30)),
                "Meeting ending after 18:00 must be rejected");
        assertFalse(
                scheduler.addMeetingOccurrence(m1.getId(), at(0, 17, 0), at(1, 10, 0)),
                "Overnight meeting spanning multiple dates must be rejected");
        assertTrue(
                scheduler.addMeetingOccurrence(m1.getId(), at(0, 9, 0), at(0, 18, 0)),
                "Meeting exactly matching 09:00-18:00 working hours should succeed");

        scheduler.configureWorkingHours(LocalTime.of(8, 0), LocalTime.of(20, 0));
        Meeting m2 = scheduler.createMeeting(Set.of("u2"), MeetingType.ONE_TIME);
        assertTrue(
                scheduler.addMeetingOccurrence(m2.getId(), at(1, 8, 0), at(1, 9, 0)),
                "Meeting at 08:00 should succeed after reconfiguring working hours");

        assertThrows(IllegalArgumentException.class,
                () -> scheduler.configureWorkingHours(LocalTime.of(18, 0), LocalTime.of(9, 0)),
                "Working hours start after end must throw IllegalArgumentException");
        assertThrows(IllegalArgumentException.class,
                () -> scheduler.configureWorkingHours(LocalTime.of(9, 0), LocalTime.of(9, 0)),
                "Zero-length working hours (09:00-09:00) must throw IllegalArgumentException");
        assertThrows(IllegalArgumentException.class,
                () -> scheduler.configureWorkingHours(null, LocalTime.of(18, 0)),
                "Null working hours must throw IllegalArgumentException");
    }

    private static void testOverlapDetectionAndAdjacentSlots() {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        MeetingRoom room = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

        Meeting base = scheduler.createMeeting(Set.of("u1"), MeetingType.ONE_TIME);
        assertTrue(scheduler.addMeetingOccurrence(base.getId(), at(0, 10, 0), at(0, 11, 0)),
                "Base booking 10:00-11:00 should succeed");

        LocalDateTime[][] overlapping = {
                { at(0, 10, 0), at(0, 11, 0) },
                { at(0, 10, 30), at(0, 11, 30) },
                { at(0, 9, 30), at(0, 10, 30) },
                { at(0, 9, 0), at(0, 12, 0) },
                { at(0, 10, 15), at(0, 10, 45) }
        };
        for (LocalDateTime[] pair : overlapping) {
            Meeting candidate = scheduler.createMeeting(Set.of("u2"), MeetingType.ONE_TIME);
            assertFalse(
                    scheduler.addMeetingOccurrence(candidate.getId(), pair[0], pair[1]),
                    "Overlapping slot " + pair[0].toLocalTime() + "-" + pair[1].toLocalTime()
                            + " must be rejected");
        }

        Meeting before = scheduler.createMeeting(Set.of("u3"), MeetingType.ONE_TIME);
        assertTrue(scheduler.addMeetingOccurrence(before.getId(), at(0, 9, 0), at(0, 10, 0)),
                "Adjacent slot 09:00-10:00 before 10:00-11:00 must succeed");

        Meeting after = scheduler.createMeeting(Set.of("u4"), MeetingType.ONE_TIME);
        assertTrue(scheduler.addMeetingOccurrence(after.getId(), at(0, 11, 0), at(0, 12, 0)),
                "Adjacent slot 11:00-12:00 after 10:00-11:00 must succeed");

        assertEquals(3, scheduler.getRoomSchedule(room.getId()).size(),
                "Room should have 3 non-overlapping slots");
    }

    private static void testSameMeetingOverlapAcrossRooms() {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        MeetingRoom r1 = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);
        MeetingRoom r2 = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

        Meeting recurring = scheduler.createMeeting(Set.of("u1", "u2"), MeetingType.RECURRING);
        assertTrue(scheduler.addMeetingOccurrence(recurring.getId(), at(0, 10, 0), at(0, 11, 0)),
                "First occurrence should succeed");
        assertFalse(scheduler.addMeetingOccurrence(recurring.getId(), at(0, 10, 30), at(0, 11, 30)),
                "Same meeting must not book an overlapping occurrence even if another room is free");
        assertEquals(1, recurring.getOccurrences().size(), "Meeting should still have only 1 occurrence");

        int totalBookedSlots = scheduler.getRoomSchedule(r1.getId()).size()
                + scheduler.getRoomSchedule(r2.getId()).size();
        assertEquals(1, totalBookedSlots, "Second room must not be booked for self-overlapping meeting");
    }

    private static void testRecurringMeetingAndValidation() {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        MeetingRoom room = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

        Meeting oneTime = scheduler.createMeeting(Set.of("u1"), MeetingType.ONE_TIME);
        try {
            scheduler.addRecurringMeetingOccurrences(oneTime.getId(), at(0, 10, 0), at(0, 11, 0), 3);
            throw new AssertionError("Expected IllegalArgumentException for ONE_TIME meeting");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("not recurring"),
                    "Error message should clearly state meeting is not recurring, got: " + e.getMessage());
        }

        Meeting recurring = scheduler.createMeeting(Set.of("u1", "u2"), MeetingType.RECURRING);
        assertThrows(IllegalArgumentException.class,
                () -> scheduler.addRecurringMeetingOccurrences(recurring.getId(), at(0, 10, 0), at(0, 11, 0), 0),
                "days = 0 must throw IllegalArgumentException");
        assertThrows(IllegalArgumentException.class,
                () -> scheduler.addRecurringMeetingOccurrences(recurring.getId(), at(0, 10, 0), at(0, 11, 0), 8),
                "days = 8 (> 1 week) must throw IllegalArgumentException");

        assertTrue(
                scheduler.addRecurringMeetingOccurrences(recurring.getId(), at(0, 10, 0), at(0, 11, 0), 7),
                "7-day recurring meeting should succeed");
        assertEquals(7, recurring.getOccurrences().size(), "Recurring meeting should have 7 occurrences");
        assertEquals(7, scheduler.getRoomSchedule(room.getId()).size(), "Room should have 7 booked slots");
    }

    private static void testRecurringMeetingRollback() {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        MeetingRoom room = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

        Meeting blocker = scheduler.createMeeting(Set.of("blocker"), MeetingType.ONE_TIME);
        assertTrue(scheduler.addMeetingOccurrence(blocker.getId(), at(2, 10, 0), at(2, 11, 0)),
                "Blocker on day 2 should succeed");

        Meeting recurring = scheduler.createMeeting(Set.of("u1", "u2"), MeetingType.RECURRING);
        assertFalse(
                scheduler.addRecurringMeetingOccurrences(recurring.getId(), at(0, 10, 0), at(0, 11, 0), 5),
                "Recurring booking must fail when day 2 conflicts");

        assertEquals(0, recurring.getOccurrences().size(),
                "Failed recurring booking must leave 0 occurrences on the meeting");
        assertEquals(1, scheduler.getRoomSchedule(room.getId()).size(),
                "Rollback must release days 0, 1, 3, 4 so only the blocker slot remains");
    }

    private static void testCancelOccurrenceAndPermissions() {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        MeetingRoom room = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

        Meeting recurring = scheduler.createMeeting(Set.of("u1", "u2"), MeetingType.RECURRING);
        assertTrue(scheduler.addRecurringMeetingOccurrences(recurring.getId(), at(0, 10, 0), at(0, 11, 0), 2),
                "2-day recurring booking should succeed");

        MeetingOccurrence day0Occ = recurring.getOccurrences().stream()
                .filter(o -> o.getSlot().getStartTime().equals(at(0, 10, 0)))
                .findFirst()
                .orElseThrow();

        assertThrows(SecurityException.class,
                () -> scheduler.removeMeetingOccurrence(recurring.getId(), day0Occ.getOccurrenceId(), "outsider"),
                "Non-participant must not be allowed to cancel an occurrence");
        assertEquals(2, recurring.getOccurrences().size(), "Unauthorized cancel must not alter occurrences");

        scheduler.removeMeetingOccurrence(recurring.getId(), day0Occ.getOccurrenceId(), "u2");
        assertEquals(1, recurring.getOccurrences().size(), "Meeting should have 1 remaining occurrence");
        assertEquals(1, scheduler.getRoomSchedule(room.getId()).size(),
                "Cancelled occurrence must also cancel the slot on the MeetingRoom");

        Meeting replacement = scheduler.createMeeting(Set.of("u3"), MeetingType.ONE_TIME);
        assertTrue(
                scheduler.addMeetingOccurrence(replacement.getId(), at(0, 10, 0), at(0, 11, 0)),
                "Cancelled Day 0 slot should be bookable by another meeting");
    }

    private static void testCancelMeetingAndPermissions() {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        MeetingRoom room = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

        Meeting recurring = scheduler.createMeeting(Set.of("u1", "u2"), MeetingType.RECURRING);
        assertTrue(scheduler.addRecurringMeetingOccurrences(recurring.getId(), at(0, 14, 0), at(0, 15, 0), 3),
                "3-day recurring booking should succeed");

        assertThrows(SecurityException.class,
                () -> scheduler.removeMeeting(recurring.getId(), "intruder"),
                "Non-participant must not be allowed to cancel the meeting");
        assertEquals(3, scheduler.getRoomSchedule(room.getId()).size(),
                "Unauthorized removal must leave booked slots intact");

        scheduler.removeMeeting(recurring.getId(), "u1");
        assertEquals(0, scheduler.getRoomSchedule(room.getId()).size(),
                "Removing meeting must cancel all its booked slots on MeetingRoom");

        Meeting replacement = scheduler.createMeeting(Set.of("u3"), MeetingType.ONE_TIME);
        assertTrue(
                scheduler.addMeetingOccurrence(replacement.getId(), at(0, 14, 0), at(0, 15, 0)),
                "Freed slot from cancelled meeting should be bookable again");
    }

    private static void testUserUpcomingMeetings() {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

        Meeting upcomingAlice = scheduler.createMeeting(Set.of("alice", "bob"), MeetingType.ONE_TIME);
        assertTrue(scheduler.addMeetingOccurrence(upcomingAlice.getId(), at(0, 10, 0), at(0, 11, 0)),
                "Future meeting for Alice should succeed");

        Meeting pastAlice = scheduler.createMeeting(Set.of("alice"), MeetingType.ONE_TIME);
        LocalDate pastDate = LocalDate.now().minusDays(2);
        assertTrue(
                scheduler.addMeetingOccurrence(pastAlice.getId(),
                        LocalDateTime.of(pastDate, LocalTime.of(10, 0)),
                        LocalDateTime.of(pastDate, LocalTime.of(11, 0))),
                "Past meeting booking should succeed");

        Meeting otherUsers = scheduler.createMeeting(Set.of("carol"), MeetingType.ONE_TIME);
        assertTrue(scheduler.addMeetingOccurrence(otherUsers.getId(), at(0, 12, 0), at(0, 13, 0)),
                "Future meeting for Carol should succeed");

        List<Meeting> aliceUpcoming = scheduler.getUserUpcomingMeetings("alice");
        assertEquals(1, aliceUpcoming.size(), "Alice should have exactly 1 upcoming meeting");
        assertEquals(upcomingAlice.getId(), aliceUpcoming.get(0).getId(),
                "Alice's upcoming list must contain only her future meeting");

        assertEquals(1, scheduler.getUserUpcomingMeetings("bob").size(), "Bob should see 1 upcoming meeting");
        assertEquals(0, scheduler.getUserUpcomingMeetings("dave").size(), "Dave should see 0 upcoming meetings");
    }

    private static void testInputValidationAndDefensiveConstructors() {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

        assertThrows(NullPointerException.class, () -> new MeetingRoom(null),
                "MeetingRoom(null) must reject null size");
        assertThrows(IllegalArgumentException.class, () -> new Meeting(Set.of("u1"), null),
                "Meeting with null type must throw IllegalArgumentException");
        assertThrows(IllegalArgumentException.class,
                () -> new MeetingRoomSlot(at(0, 11, 0), at(0, 10, 0)),
                "MeetingRoomSlot with start >= end must throw IllegalArgumentException");

        assertThrows(IllegalArgumentException.class,
                () -> scheduler.createMeeting(null, MeetingType.ONE_TIME),
                "Null participants must throw IllegalArgumentException");
        assertThrows(IllegalArgumentException.class,
                () -> scheduler.createMeeting(Set.of(), MeetingType.ONE_TIME),
                "Empty participants must throw IllegalArgumentException");

        assertThrows(IllegalArgumentException.class,
                () -> scheduler.getRoomSchedule(UUID.randomUUID()),
                "Unknown roomId in getRoomSchedule must throw IllegalArgumentException");
        assertThrows(IllegalArgumentException.class,
                () -> scheduler.changeRoomAvailability(UUID.randomUUID(), MeetingRoomStatus.UNDER_MAINTENANCE),
                "Unknown roomId in changeRoomAvailability must throw IllegalArgumentException");

        Meeting m = scheduler.createMeeting(Set.of("u1"), MeetingType.ONE_TIME);
        assertThrows(IllegalArgumentException.class,
                () -> scheduler.addMeetingOccurrence(m.getId(), at(0, 11, 0), at(0, 10, 0)),
                "startTime > endTime must throw IllegalArgumentException");
        assertThrows(IllegalArgumentException.class,
                () -> scheduler.addMeetingOccurrence(m.getId(), at(0, 10, 0), at(0, 10, 0)),
                "startTime == endTime must throw IllegalArgumentException");
        assertThrows(IllegalArgumentException.class,
                () -> scheduler.addMeetingOccurrence(UUID.randomUUID(), at(0, 10, 0), at(0, 11, 0)),
                "Unknown meetingId must throw IllegalArgumentException");
    }

    private static void testConcurrentBooking() throws Exception {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        MeetingRoom room = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

        int threads = 10;
        List<Meeting> meetings = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            meetings.add(scheduler.createMeeting(Set.of("user-" + i), MeetingType.ONE_TIME));
        }

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (Meeting m : meetings) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    if (scheduler.addMeetingOccurrence(m.getId(), at(0, 10, 0), at(0, 11, 0))) {
                        successes.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertEquals(1, successes.get(), "Exactly 1 concurrent booking request should succeed");
        assertEquals(1, scheduler.getRoomSchedule(room.getId()).size(),
                "Room should have exactly 1 booked slot after concurrent requests");
    }

    private static void testConcurrentSameMeeting() throws Exception {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        List<MeetingRoom> rooms = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            rooms.add(scheduler.addMeetingRoom(MeetingRoomSize.SMALL));
        }

        Meeting oneTime = scheduler.createMeeting(Set.of("alice"), MeetingType.ONE_TIME);

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int hourOffset = i % 4;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    try {
                        if (scheduler.addMeetingOccurrence(oneTime.getId(),
                                at(0, 9 + hourOffset, 0), at(0, 10 + hourOffset, 0))) {
                            successes.incrementAndGet();
                        }
                    } catch (IllegalStateException expectedAfterFirstWins) {
                        // Expected once another thread already attached the ONE_TIME occurrence
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertEquals(1, successes.get(), "Only 1 thread may attach an occurrence to a ONE_TIME meeting");
        assertEquals(1, oneTime.getOccurrences().size(), "ONE_TIME meeting must end up with exactly 1 occurrence");

        int totalBookedSlots = rooms.stream().mapToInt(r -> scheduler.getRoomSchedule(r.getId()).size()).sum();
        assertEquals(1, totalBookedSlots, "Only 1 room slot should remain booked");
    }

    private static void testConcurrencyStress() throws Exception {
        MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
        MeetingRoom r1 = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);
        MeetingRoom r2 = scheduler.addMeetingRoom(MeetingRoomSize.MEDIUM);

        int workers = 6;
        int iterations = 100;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        for (int w = 0; w < workers; w++) {
            final int workerId = w;
            futures.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < iterations; i++) {
                    if (workerId == 0) {
                        scheduler.configureWorkingHours(
                                LocalTime.of(8 + (i % 2), 0),
                                LocalTime.of(18 + (i % 2), 0));
                        scheduler.changeRoomAvailability(r2.getId(),
                                (i % 2 == 0) ? MeetingRoomStatus.UNDER_MAINTENANCE : MeetingRoomStatus.AVAILABLE);
                    } else if (workerId == 1 && i % 20 == 0) {
                        scheduler.addMeetingRoom(MeetingRoomSize.SMALL);
                    } else {
                        Meeting m = scheduler.createMeeting(Set.of("user-" + workerId), MeetingType.ONE_TIME);
                        int day = i % 5;
                        int hour = 9 + (i % 8);
                        if (scheduler.addMeetingOccurrence(m.getId(), at(day, hour, 0), at(day, hour + 1, 0))) {
                            if (i % 3 == 0) {
                                scheduler.removeMeeting(m.getId(), "user-" + workerId);
                            }
                        }
                        scheduler.getRoomSchedule(r1.getId());
                        scheduler.getUserUpcomingMeetings("user-" + workerId);
                    }
                }
                return null;
            }));
        }

        start.countDown();
        for (Future<?> f : futures) {
            f.get(); // Re-throws any ConcurrentModificationException or unexpected runtime exception
        }
        pool.shutdown();
    }

    private static void testCustomStrategy() {
        RoomSelectionStrategy largestFirst = (rooms, participantCount) -> rooms.stream()
                .filter(r -> r.getSize().getCapacity() >= participantCount)
                .max(Comparator.comparingInt(r -> r.getSize().getCapacity()))
                .orElseThrow(() -> new IllegalStateException("No suitable room is available"));

        MeetingRoomScheduler scheduler = new MeetingRoomScheduler(largestFirst);
        MeetingRoom small = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);
        MeetingRoom large = scheduler.addMeetingRoom(MeetingRoomSize.LARGE);

        Meeting m = scheduler.createMeeting(Set.of("u1", "u2"), MeetingType.ONE_TIME);
        assertTrue(scheduler.addMeetingOccurrence(m.getId(), at(0, 10, 0), at(0, 11, 0)),
                "Custom strategy booking should succeed");

        MeetingRoom assigned = m.getOccurrences().get(0).getRoom();
        assertEquals(large.getId(), assigned.getId(),
                "Custom largest-first strategy should pick LARGE instead of SMALL");
        assertEquals(0, scheduler.getRoomSchedule(small.getId()).size(), "SMALL room should remain unbooked");
    }

    // --- Test Helpers ---

    private static LocalDateTime at(int dayOffset, int hour, int minute) {
        return LocalDateTime.of(BASE_DATE.plusDays(dayOffset), LocalTime.of(hour, minute));
    }

    private static Set<String> participants(int count) {
        List<String> list = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            list.add("user-" + i);
        }
        return Set.copyOf(list);
    }

    private static void runTest(String name, ThrowingRunnable test) {
        try {
            test.run();
            passed++;
            System.out.println("[PASS] " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("[FAIL] " + name + " -> " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertFalse(boolean condition, String message) {
        if (condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertNull(Object actual, String message) {
        if (actual != null) {
            throw new AssertionError(message + " (expected null, actual: " + actual + ")");
        }
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(message + " (expected: " + expected + ", actual: " + actual + ")");
        }
    }

    private static void assertThrows(Class<? extends Throwable> expectedType, Runnable action, String message) {
        try {
            action.run();
        } catch (Throwable t) {
            if (expectedType.isInstance(t)) {
                return;
            }
            throw new AssertionError(message + " (expected " + expectedType.getSimpleName()
                    + " but threw " + t.getClass().getSimpleName() + ": " + t.getMessage() + ")");
        }
        throw new AssertionError(
                message + " (expected " + expectedType.getSimpleName() + " but nothing was thrown)");
    }
}
