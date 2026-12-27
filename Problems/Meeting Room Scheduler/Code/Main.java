import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import entities.Meeting;
import entities.MeetingOccurence;
import entities.MeetingRoom;
import enums.MeetingRoomSize;
import enums.MeetingRoomStatus;
import enums.MeetingType;
import services.MeetingRoomScheduler;
import strategies.RoomSelectionStrategy;

public class Main {
        private static final LocalDate BASE_DATE = LocalDate.of(2027, 1, 4);

        private static int passed = 0;
        private static int failed = 0;

        public static void main(String[] args) throws Exception {
                runTest("1. Room management & availability status", Main::testRoomManagementAndStatus);
                runTest("2. One-time meeting & room capacity", Main::testOneTimeMeetingAndCapacity);
                runTest("3. Working hours enforcement & configuration", Main::testWorkingHoursEnforcement);
                runTest("4. Overlap detection & adjacent slots", Main::testOverlapDetectionAndAdjacentSlots);
                runTest("5. Same meeting cannot overlap itself across rooms", Main::testSameMeetingOverlapAcrossRooms);
                runTest("6. Recurring meeting (up to 7 days) & validation", Main::testRecurringMeetingAndValidation);
                runTest("7. Recurring meeting rollback on partial conflict", Main::testRecurringMeetingRollback);
                runTest("8. Cancel single occurrence frees room slot", Main::testCancelOccurrenceFreesSlot);
                runTest("9. Cancel full meeting frees all room slots", Main::testCancelMeetingFreesAllSlots);
                runTest("10. Input validation & edge cases", Main::testInputValidation);
                runTest("11. Concurrent booking allows only one winner", Main::testConcurrentBooking);
                runTest("12. Custom RoomSelectionStrategy (best-fit)", Main::testCustomStrategy);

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
                scheduler.changeRoomAvailability(small.getId(), MeetingRoomStatus.UNBER_MAINTAINANCE);
                scheduler.changeRoomAvailability(large.getId(), MeetingRoomStatus.UNBER_MAINTAINANCE);

                assertFalse(
                                scheduler.addMeetingOccurence(m1.getId(), at(0, 10, 0), at(0, 11, 0)),
                                "Booking must fail when all rooms are under maintenance");

                scheduler.changeRoomAvailability(small.getId(), MeetingRoomStatus.AVAILABLE);
                assertTrue(
                                scheduler.addMeetingOccurence(m1.getId(), at(0, 10, 0), at(0, 11, 0)),
                                "Booking must succeed once room becomes AVAILABLE again");

                scheduler.removeMeetingRoom(small.getId());
                Meeting m2 = scheduler.createMeeting(Set.of("carol"), MeetingType.ONE_TIME);
                assertFalse(
                                scheduler.addMeetingOccurence(m2.getId(), at(0, 12, 0), at(0, 13, 0)),
                                "Booking must fail when the only available room was removed");
        }

        private static void testOneTimeMeetingAndCapacity() {
                MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
                scheduler.addMeetingRoom(MeetingRoomSize.SMALL);
                MeetingRoom large = scheduler.addMeetingRoom(MeetingRoomSize.LARGE);

                Meeting smallMeeting = scheduler.createMeeting(Set.of("u1", "u2", "u3"), MeetingType.ONE_TIME);
                assertTrue(
                                scheduler.addMeetingOccurence(smallMeeting.getId(), at(0, 10, 0), at(0, 11, 0)),
                                "3-person meeting should book successfully");
                assertEquals(1, smallMeeting.getOccurences().size(), "Meeting should have 1 occurrence");

                Meeting largeMeeting = scheduler.createMeeting(participants(15), MeetingType.ONE_TIME);
                assertTrue(
                                scheduler.addMeetingOccurence(largeMeeting.getId(), at(0, 10, 0), at(0, 11, 0)),
                                "15-person meeting should fit in LARGE room");
                assertEquals(1, scheduler.getRoomSchedule(large.getId()).size(),
                                "LARGE room should have 1 booked slot");

                Meeting tooBig = scheduler.createMeeting(participants(25), MeetingType.ONE_TIME);
                assertFalse(
                                scheduler.addMeetingOccurence(tooBig.getId(), at(0, 14, 0), at(0, 15, 0)),
                                "25-person meeting exceeds max room size (20) and must fail");

                assertThrows(IllegalStateException.class,
                                () -> scheduler.addMeetingOccurence(smallMeeting.getId(), at(0, 15, 0), at(0, 16, 0)),
                                "ONE_TIME meeting should reject adding a second occurrence");
        }

        private static void testWorkingHoursEnforcement() {
                MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
                scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

                Meeting m1 = scheduler.createMeeting(Set.of("u1"), MeetingType.ONE_TIME);
                assertFalse(
                                scheduler.addMeetingOccurence(m1.getId(), at(0, 8, 30), at(0, 9, 30)),
                                "Meeting starting before 09:00 must be rejected");
                assertFalse(
                                scheduler.addMeetingOccurence(m1.getId(), at(0, 17, 30), at(0, 18, 30)),
                                "Meeting ending after 18:00 must be rejected");
                assertFalse(
                                scheduler.addMeetingOccurence(m1.getId(), at(0, 17, 0), at(1, 10, 0)),
                                "Overnight meeting spanning multiple dates must be rejected");
                assertTrue(
                                scheduler.addMeetingOccurence(m1.getId(), at(0, 9, 0), at(0, 18, 0)),
                                "Meeting exactly matching 09:00-18:00 working hours should succeed");

                scheduler.configureWorkingHours(LocalTime.of(8, 0), LocalTime.of(20, 0));
                Meeting m2 = scheduler.createMeeting(Set.of("u2"), MeetingType.ONE_TIME);
                assertTrue(
                                scheduler.addMeetingOccurence(m2.getId(), at(1, 8, 0), at(1, 9, 0)),
                                "Meeting at 08:00 should succeed after reconfiguring working hours");

                assertThrows(IllegalArgumentException.class,
                                () -> scheduler.configureWorkingHours(LocalTime.of(18, 0), LocalTime.of(9, 0)),
                                "Working hours start after end must throw IllegalArgumentException");
        }

        private static void testOverlapDetectionAndAdjacentSlots() {
                MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
                MeetingRoom room = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

                Meeting base = scheduler.createMeeting(Set.of("u1"), MeetingType.ONE_TIME);
                assertTrue(scheduler.addMeetingOccurence(base.getId(), at(0, 10, 0), at(0, 11, 0)),
                                "Base booking 10:00-11:00 should succeed");

                LocalDateTime[][] overlapping = {
                                { at(0, 10, 0), at(0, 11, 0) }, // exact match
                                { at(0, 10, 30), at(0, 11, 30) }, // partial overlap at end
                                { at(0, 9, 30), at(0, 10, 30) }, // partial overlap at start
                                { at(0, 9, 0), at(0, 12, 0) }, // wraps existing
                                { at(0, 10, 15), at(0, 10, 45) } // inside existing
                };
                for (LocalDateTime[] pair : overlapping) {
                        Meeting candidate = scheduler.createMeeting(Set.of("u2"), MeetingType.ONE_TIME);
                        assertFalse(
                                        scheduler.addMeetingOccurence(candidate.getId(), pair[0], pair[1]),
                                        "Overlapping slot " + pair[0].toLocalTime() + "-" + pair[1].toLocalTime()
                                                        + " must be rejected");
                }

                Meeting before = scheduler.createMeeting(Set.of("u3"), MeetingType.ONE_TIME);
                assertTrue(scheduler.addMeetingOccurence(before.getId(), at(0, 9, 0), at(0, 10, 0)),
                                "Adjacent slot 09:00-10:00 before 10:00-11:00 must succeed");

                Meeting after = scheduler.createMeeting(Set.of("u4"), MeetingType.ONE_TIME);
                assertTrue(scheduler.addMeetingOccurence(after.getId(), at(0, 11, 0), at(0, 12, 0)),
                                "Adjacent slot 11:00-12:00 after 10:00-11:00 must succeed");

                assertEquals(3, scheduler.getRoomSchedule(room.getId()).size(),
                                "Room should have 3 non-overlapping slots");
        }

        private static void testSameMeetingOverlapAcrossRooms() {
                MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
                MeetingRoom r1 = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);
                MeetingRoom r2 = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

                Meeting recurring = scheduler.createMeeting(Set.of("u1", "u2"), MeetingType.RECURRING);
                assertTrue(scheduler.addMeetingOccurence(recurring.getId(), at(0, 10, 0), at(0, 11, 0)),
                                "First occurrence should succeed");
                assertFalse(scheduler.addMeetingOccurence(recurring.getId(), at(0, 10, 30), at(0, 11, 30)),
                                "Same meeting must not book an overlapping occurrence even if another room is free");
                assertEquals(1, recurring.getOccurences().size(), "Meeting should still have only 1 occurrence");

                int totalBookedSlots = scheduler.getRoomSchedule(r1.getId()).size()
                                + scheduler.getRoomSchedule(r2.getId()).size();
                assertEquals(1, totalBookedSlots, "Second room must not be booked for self-overlapping meeting");
        }

        private static void testRecurringMeetingAndValidation() {
                MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
                MeetingRoom room = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

                Meeting oneTime = scheduler.createMeeting(Set.of("u1"), MeetingType.ONE_TIME);
                assertThrows(IllegalArgumentException.class,
                                () -> scheduler.addRecurringMeetingOccurences(oneTime.getId(), at(0, 10, 0),
                                                at(0, 11, 0), 3),
                                "ONE_TIME meeting must be rejected by addRecurringMeetingOccurences");

                Meeting recurring = scheduler.createMeeting(Set.of("u1", "u2"), MeetingType.RECURRING);
                assertThrows(IllegalArgumentException.class,
                                () -> scheduler.addRecurringMeetingOccurences(recurring.getId(), at(0, 10, 0),
                                                at(0, 11, 0), 0),
                                "days = 0 must throw IllegalArgumentException");
                assertThrows(IllegalArgumentException.class,
                                () -> scheduler.addRecurringMeetingOccurences(recurring.getId(), at(0, 10, 0),
                                                at(0, 11, 0), 8),
                                "days = 8 (> 1 week) must throw IllegalArgumentException");

                assertTrue(
                                scheduler.addRecurringMeetingOccurences(recurring.getId(), at(0, 10, 0), at(0, 11, 0),
                                                7),
                                "7-day recurring meeting should succeed");
                assertEquals(7, recurring.getOccurences().size(), "Recurring meeting should have 7 occurrences");
                assertEquals(7, scheduler.getRoomSchedule(room.getId()).size(), "Room should have 7 booked slots");
        }

        private static void testRecurringMeetingRollback() {
                MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
                MeetingRoom room = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

                // Block day 2 (0-indexed) at 10:00-11:00
                Meeting blocker = scheduler.createMeeting(Set.of("blocker"), MeetingType.ONE_TIME);
                assertTrue(scheduler.addMeetingOccurence(blocker.getId(), at(2, 10, 0), at(2, 11, 0)),
                                "Blocker on day 2 should succeed");

                Meeting recurring = scheduler.createMeeting(Set.of("u1", "u2"), MeetingType.RECURRING);
                assertFalse(
                                scheduler.addRecurringMeetingOccurences(recurring.getId(), at(0, 10, 0), at(0, 11, 0),
                                                5),
                                "Recurring booking must fail when day 2 conflicts");

                assertEquals(0, recurring.getOccurences().size(),
                                "Failed recurring booking must leave 0 occurrences on the meeting");
                assertEquals(1, scheduler.getRoomSchedule(room.getId()).size(),
                                "Rollback must release days 0, 1, 3, 4 so only the blocker slot remains");
        }

        private static void testCancelOccurrenceFreesSlot() {
                MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
                MeetingRoom room = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

                Meeting recurring = scheduler.createMeeting(Set.of("u1", "u2"), MeetingType.RECURRING);
                assertTrue(scheduler.addRecurringMeetingOccurences(recurring.getId(), at(0, 10, 0), at(0, 11, 0), 2),
                                "2-day recurring booking should succeed");

                MeetingOccurence day0Occ = recurring.getOccurences().stream()
                                .filter(o -> o.getSlot().getStartTime().equals(at(0, 10, 0)))
                                .findFirst()
                                .orElseThrow();

                scheduler.removeMeetingOccurence(recurring.getId(), day0Occ.getOccurenceId());
                assertEquals(1, recurring.getOccurences().size(), "Meeting should have 1 remaining occurrence");
                assertEquals(1, scheduler.getRoomSchedule(room.getId()).size(),
                                "Cancelled occurrence must also cancel the slot on the MeetingRoom");

                Meeting replacement = scheduler.createMeeting(Set.of("u3"), MeetingType.ONE_TIME);
                assertTrue(
                                scheduler.addMeetingOccurence(replacement.getId(), at(0, 10, 0), at(0, 11, 0)),
                                "Cancelled Day 0 slot should be bookable by another meeting");
        }

        private static void testCancelMeetingFreesAllSlots() {
                MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
                MeetingRoom room = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

                Meeting recurring = scheduler.createMeeting(Set.of("u1", "u2"), MeetingType.RECURRING);
                assertTrue(scheduler.addRecurringMeetingOccurences(recurring.getId(), at(0, 14, 0), at(0, 15, 0), 3),
                                "3-day recurring booking should succeed");

                scheduler.removeMeeting(recurring.getId());

                assertEquals(0, scheduler.getRoomSchedule(room.getId()).size(),
                                "Removing meeting must cancel all its booked slots on MeetingRoom");

                Meeting replacement = scheduler.createMeeting(Set.of("u3"), MeetingType.ONE_TIME);
                assertTrue(
                                scheduler.addMeetingOccurence(replacement.getId(), at(0, 14, 0), at(0, 15, 0)),
                                "Freed slot from cancelled meeting should be bookable again");
        }

        private static void testInputValidation() {
                MeetingRoomScheduler scheduler = new MeetingRoomScheduler();
                scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

                assertThrows(IllegalArgumentException.class,
                                () -> scheduler.createMeeting(null, MeetingType.ONE_TIME),
                                "Null participants must throw IllegalArgumentException");
                assertThrows(IllegalArgumentException.class,
                                () -> scheduler.createMeeting(Set.of(), MeetingType.ONE_TIME),
                                "Empty participants must throw IllegalArgumentException");

                Meeting m = scheduler.createMeeting(Set.of("u1"), MeetingType.ONE_TIME);
                assertThrows(IllegalArgumentException.class,
                                () -> scheduler.addMeetingOccurence(m.getId(), at(0, 11, 0), at(0, 10, 0)),
                                "startTime > endTime must throw IllegalArgumentException");
                assertThrows(IllegalArgumentException.class,
                                () -> scheduler.addMeetingOccurence(m.getId(), at(0, 10, 0), at(0, 10, 0)),
                                "startTime == endTime must throw IllegalArgumentException");
                assertThrows(IllegalArgumentException.class,
                                () -> scheduler.addMeetingOccurence(UUID.randomUUID(), at(0, 10, 0), at(0, 11, 0)),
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
                                        if (scheduler.addMeetingOccurence(m.getId(), at(0, 10, 0), at(0, 11, 0))) {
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

        private static void testCustomStrategy() {
                RoomSelectionStrategy bestFit = (rooms, participantCount) -> rooms.stream()
                                .filter(r -> r.getSize().getCapacity() >= participantCount)
                                .min(Comparator.comparingInt(r -> r.getSize().getCapacity()))
                                .orElseThrow(() -> new IllegalStateException("No suitable room is available"));

                MeetingRoomScheduler scheduler = new MeetingRoomScheduler(bestFit);
                MeetingRoom large = scheduler.addMeetingRoom(MeetingRoomSize.LARGE);
                MeetingRoom small = scheduler.addMeetingRoom(MeetingRoomSize.SMALL);

                Meeting m = scheduler.createMeeting(Set.of("u1", "u2"), MeetingType.ONE_TIME);
                assertTrue(scheduler.addMeetingOccurence(m.getId(), at(0, 10, 0), at(0, 11, 0)),
                                "Best-fit booking should succeed");

                MeetingRoom assigned = m.getOccurences().get(0).getRoom();
                assertEquals(small.getId(), assigned.getId(),
                                "Best-fit strategy should pick SMALL instead of LARGE for 2 participants");
                assertEquals(0, scheduler.getRoomSchedule(large.getId()).size(), "LARGE room should remain unbooked");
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
                        System.out.println("[FAIL] " + name + " -> " + t.getClass().getSimpleName() + ": "
                                        + t.getMessage());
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

        private static void assertEquals(Object expected, Object actual, String message) {
                if (!java.util.Objects.equals(expected, actual)) {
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
