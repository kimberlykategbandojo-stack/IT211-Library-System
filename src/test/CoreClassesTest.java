import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Dependency-free tests for the library's core classes and validation. */
public class CoreClassesTest {

    private static int passed;

    public static void main(String[] args) throws Exception {
        testLibraryEntityBase();
        testStudent();
        testBook();
        testBorrowingRecord();
        testReservation();
        testDigitalReceipt();
        testFileStorage();
        testCsvRestart();
        testLibraryServiceFlow();
        testStandardPolicyDurations();
        testReservationQueue();
        testMenuRecovery();
        testConsoleJourney();
        testBlockedWaiter();
        testQueueCapacityEdgeCases();
        testDamageAssessmentVariants();
        testStaffReturnWorkflow();
        testInjectedPolicies();
        testRegistrationAndSessions();
        testOwnershipAndStateChanges();
        testPolicyBoundaries();
        testWeekdayPickupRule();
        testPolymorphicCheckpoint();
        testRequireText();
        testStudentId();
        testFullName();
        testPhone();
        testDatesAndTimestamp();
        testValuesAndNumbers();
        testOrderedDates();
        System.out.println("Core class and validation checks passed: " + passed);
    }

    private static void testLibraryEntityBase() {
        Student student = new Student("20261234", "Ruth Gonzales", "09123456789",
                true, "2026-11-27T10:00:00");
        assertEquals("20261234", student.getId());
        assertEquals(student.getStudentId(), student.getId());

        Book book = new Book("B001", "Sample Book", "A. Writer", "Fiction", "", "#123ABC",
                Book.Status.AVAILABLE, 2, 2);
        assertEquals("B001", book.getId());

        LibraryEntity studentEntity = student;
        studentEntity.setId("20260000");
        assertInvalid(() -> studentEntity.setId("bad-id"));
        assertEquals("20260000", student.getStudentId());

        LibraryEntity bookEntity = book;
        bookEntity.setId(" B002 ");
        assertInvalid(() -> bookEntity.setId(" "));
        assertEquals("B002", book.getBookId());
    }

    private static void testStudent() {
        Student student = new Student("20261234", "Ruth Gonzales", "09123456789",
                true, "2026-11-27T10:00:00");
        assertEquals("Ruth Gonzales", student.getFullName());
        assertInvalid(() -> new Student("bad-id", "Ruth Gonzales", "09123456789",
                true, "2026-11-27T10:00:00"));
    }

    private static void testBook() {
        Book book = new Book("B001", "Sample Book", "A. Writer", "Fiction", "", "#123ABC",
                Book.Status.AVAILABLE, 2, 2);
        assertEquals(2, book.getAvailableCopies());
        assertInvalid(() -> book.setCoverColor("blue"));
        assertInvalid(() -> book.setAvailableCopies(3));
    }

    private static void testBorrowingRecord() {
        BorrowingRecord record = new BorrowingRecord();
        record.setRecordId("BR001");
        record.setStudentId("20261234");
        record.setBookId("B001");
        record.setBorrowDate("2026-11-20");
        record.setDueDate("2026-11-23");
        record.setStatus(BorrowingRecord.Status.ACTIVE);
        assertEquals("2026-11-23", record.getDueDate());
        assertInvalid(() -> record.setDueDate("2026-11-19"));
        assertInvalid(() -> record.setDamagePenalty(-1));
    }

    private static void testReservation() {
        Reservation reservation = new Reservation("RS001", "20261234", "B001",
                "2026-11-20", "2026-11-27", Reservation.Status.ACTIVE, 0, false);
        assertTrue(reservation.isActive());
        assertInvalid(() -> reservation.setExpiryDate("2026-11-19"));
        assertInvalid(() -> reservation.setExpiredPenalty(-1));
    }

    private static void testDigitalReceipt() {
        DigitalReceipt receipt = new DigitalReceipt("RC001", "20261234", "Ruth Gonzales",
                "B001", "Sample Book", "A. Writer", "2026-11-20T10:00:00",
                "2026-11-23", "3 days", "ACTIVE", "");
        assertEquals("RC001", receipt.getReceiptNo());
        assertInvalid(() -> receipt.setDuration("zero days"));
        assertInvalid(() -> receipt.setStatus("UNKNOWN"));
    }

    /** Exercise the real disk adapter without touching the user's data folder. */
    private static void testCsvRestart() throws Exception {
        Path dir = Files.createTempDirectory("library-test-");
        Path csv = dir.resolve("library-data.csv");
        Path legacy = dir.resolve("library-data.txt");
        try {
            String id = "20261234";
            FileStorage disk = new FileStorage(dir);
            LibraryService app = new LibraryService(disk);
            assertTrue(Files.readString(csv).startsWith("type,field1,"));
            assertEquals(true, app.registerStudent(id, "Test Reader", "1234567", true).get("success"));
            String title = "Line one, \"quoted\" | slash\\\r\nLine two \u00f1";
            app.getBook("B001").setTitle(title);
            Map<String, Object> loan = app.borrowBook(id, "B001");
            String record = (String) loan.get("recordId");
            assertEquals(null, app.getBorrowedBooks(id).get(0).get("extensionRejection"));
            Object preview = app.getBorrowedBooks(id).get(0).get("extensionPreview");
            assertEquals(LocalDate.now().plusDays(5).toString(), preview);
            assertEquals(preview, app.extendBorrowing(id, record).get("newDueDate"));
            app.reserveOrThrow(id, "B002");
            String waiting = "20261235";
            app.registerStudent(waiting, "Next Reader", "7654321", true);
            app.reserveOrThrow(waiting, "B002");
            LibraryService reopened = new LibraryService(new FileStorage(dir));
            assertEquals(title, reopened.getBook("B001").getTitle());
            assertEquals(1, reopened.getReservations(waiting).get(0).get("queuePosition"));
            assertEquals(true, reopened.loginStudent(id).get("success"));
            assertEquals(1, reopened.getBook("B001").getAvailableCopies());
            assertEquals(loan.get("receiptNo"), reopened.getReceipts(id).get(0).get("receiptNo"));
            assertEquals("ACTIVE", reopened.getReservations(id).get(0).get("status"));
            Object reason = reopened.getBorrowedBooks(id).get(0).get("extensionRejection");
            assertTrue(reason != null);
            assertEquals(reason, reopened.extendBorrowing(id, record).get("message"));
            reopened.requestReturn(id, record);
            reopened.confirmReturn(record, "minor", "", "", "Test Librarian");
            reopened = new LibraryService(new FileStorage(dir));
            assertTrue(reopened.borrowingBlockedReason(id) != null);
            reopened.confirmPenaltySettlement("damage", record, "Test Librarian");
            reopened = new LibraryService(new FileStorage(dir));
            assertEquals(null, reopened.borrowingBlockedReason(id));
            Map<String, Object> next = reopened.borrowBook(id, "B003");
            assertEquals(true, next.get("success"));
            assertTrue(!record.equals(next.get("recordId")));

            String original = String.join("\n", disk.readAllLines());
            Files.writeString(legacy, original);
            Files.delete(csv);
            LibraryService migrated = new LibraryService(new FileStorage(dir));
            assertEquals(title, migrated.getBook("B001").getTitle());
            assertEquals(original, Files.readString(legacy));
            assertTrue(Files.exists(csv));

            String good = Files.readString(csv);
            for (String bad : List.of("", "invalid,data", good.substring(0, good.indexOf("COUNTER,")),
                    good.replaceFirst("(?m)^STUDENT,.*\\r?\\n", ""),
                    good + "\"unfinished", good.replace("STUDENT,\"20261234\"", "STUDENT,\"bad\""))) {
                Files.writeString(csv, bad);
                try {
                    new LibraryService(new FileStorage(dir));
                    throw new AssertionError("Damaged CSV accepted");
                } catch (UncheckedIOException ex) {
                    assertTrue(ex.getMessage().contains("restore a backup"));
                    assertEquals(bad, Files.readString(csv));
                }
            }
        } finally {
            Files.deleteIfExists(csv);
            Files.deleteIfExists(legacy);
            Files.delete(dir);
        }
    }

    private static void testFileStorage() {
        String escapedRecord = "STUDENT|" + FileStorage.escape("Ada|Lovelace");
        String[] fields = FileStorage.splitRecord(escapedRecord);
        assertEquals("Ada|Lovelace", fields[1]);
        assertEquals("one\\two", FileStorage.unescape(FileStorage.escape("one\\two")));
    }

    private static void testLibraryServiceFlow() {
        LibraryService service = new LibraryService(new MemoryStorage());
        Map<String, Object> invalid = service.registerStudent("not-an-id", "Ruth Gonzales",
                "09123456789", true);
        assertEquals(false, invalid.get("success"));

        Map<String, Object> registered = service.registerStudent("20261234", "Ruth Gonzales",
                "09123456789", true);
        assertEquals(true, registered.get("success"));
        assertTrue(!service.listBooks("", "").isEmpty());

        Map<String, Object> borrowed = service.borrowBook("20261234", "B001");
        assertEquals(true, borrowed.get("success"));
        Map<String, Object> receiptResult = service.getReceipt("20261234",
                String.valueOf(borrowed.get("receiptNo")));
        assertEquals(true, receiptResult.get("success"));
        @SuppressWarnings("unchecked")
        Map<String, Object> receipt = (Map<String, Object>) receiptResult.get("receipt");
        assertEquals("1984", receipt.get("bookTitle"));
    }

    private static void testStandardPolicyDurations() {
        MemoryStorage storage = new MemoryStorage();
        LibraryService service = new LibraryService(storage,
                new StandardBorrowingPolicy(), new StandardReservationPolicy(),
                new StandardPenaltyPolicy(), new StandardRegistrationPolicy());
        String studentId = "20261234";
        assertEquals(true, service.registerStudent(studentId, "Ruth Gonzales",
                "09123456789", true).get("success"));

        Map<String, Object> borrowed = service.borrowBook(studentId, "B001");
        assertEquals(true, borrowed.get("success"));
        LocalDate borrowDate = LocalDate.parse((String) borrowed.get("borrowDate"));
        String recordId = (String) borrowed.get("recordId");
        assertEquals(borrowDate.plusDays(3).toString(), borrowed.get("dueDate"));

        Map<String, Object> extended = service.extendBorrowing(studentId, recordId);
        assertEquals(true, extended.get("success"));
        assertEquals(borrowDate.plusDays(5).toString(), extended.get("newDueDate"));
        assertEquals(false, service.extendBorrowing(studentId, recordId).get("success"));

        Map<String, Object> reservation = service.createReservation(studentId, "B002");
        assertEquals(true, reservation.get("success"));
        LocalDate reserveDate = LocalDate.parse((String) reservation.get("reserveDate"));
        assertEquals(reserveDate.plusDays(7).toString(), reservation.get("expiryDate"));
    }

    private static void testDamageAssessmentVariants() {
        Map<String, Integer> charges = Map.of("none", 0, "minor", 50, "moderate", 150, "severe", 300);
        for (Map.Entry<String, Integer> variant : charges.entrySet()) {
            MemoryStorage storage = new MemoryStorage();
            LibraryService service = new LibraryService(storage);
            String studentId = "20261234";
            assertEquals(true, service.registerStudent(studentId, "Ruth Gonzales",
                    "09123456789", true).get("success"));
            Map<String, Object> borrowed = service.borrowBook(studentId, "B001");
            assertEquals(true, borrowed.get("success"));
            String recordId = (String) borrowed.get("recordId");
            assertEquals(true, service.returnBook(studentId, recordId, "ignored").get("success"));
            assertEquals(false, service.confirmReturn(recordId, "unknown", "", "", "Test Librarian")
                    .get("success"));

            Map<String, Object> returned = service.confirmReturn(
                    recordId, variant.getKey(), "", "", "Test Librarian");
            assertEquals(true, returned.get("success"));
            Map<String, Object> history = service.getTransactionHistory(studentId).stream()
                    .filter(row -> recordId.equals(row.get("recordId"))).findFirst().orElseThrow();
            assertEquals(variant.getKey(), history.get("damageCategory"));
            assertEquals(variant.getValue(), history.get("damagePenalty"));
        }
    }

    private static void testStaffReturnWorkflow() {
        LibraryService service = new LibraryService(new MemoryStorage());
        String studentId = "20261234";
        assertEquals(true, service.registerStudent(studentId, "Ruth Gonzales",
                "09123456789", true).get("success"));

        Map<String, Object> borrowed = service.borrowBook(studentId, "B001");
        assertEquals(true, borrowed.get("success"));
        String recordId = (String) borrowed.get("recordId");
        assertEquals(0, ((List<?>) service.getStaffOverview().get("pendingReturns")).size());

        assertEquals(true, service.returnBook(studentId, recordId, "ignored").get("success"));
        Map<String, Object> pending = (Map<String, Object>) service.getTransactionHistory(studentId).stream()
                .filter(row -> recordId.equals(row.get("recordId"))).findFirst().orElseThrow();
        assertEquals("PENDING_RETURN", pending.get("status"));
        assertEquals(1, ((List<?>) service.getStaffOverview().get("pendingReturns")).size());
        assertEquals(1, service.getBook("B001").getAvailableCopies());

        assertEquals(false, service.confirmReturn(recordId, "unknown", "", "", "Test Librarian")
                .get("success"));
        assertEquals(false, service.confirmReturn(recordId, "minor", "75", "", "Test Librarian")
                .get("success"));
        assertEquals(false, service.confirmReturn(recordId, "minor", "-1", "Repair", "Test Librarian")
                .get("success"));

        Map<String, Object> confirmed = service.confirmReturn(
                recordId, "minor", "75", "Repair", "Test Librarian");
        assertEquals(true, confirmed.get("success"));
        assertEquals(125, confirmed.get("totalPenalty"));
        assertEquals(0, ((List<?>) service.getStaffOverview().get("pendingReturns")).size());

        Map<String, Object> returned = (Map<String, Object>) service.getTransactionHistory(studentId).stream()
                .filter(row -> recordId.equals(row.get("recordId"))).findFirst().orElseThrow();
        assertEquals("RETURNED", returned.get("status"));
        assertEquals("minor", returned.get("damageCategory"));
        assertEquals(50, returned.get("damagePenalty"));
        assertEquals(75, returned.get("otherPenalty"));
        assertEquals(true, service.confirmPenaltySettlement("other", recordId, "Test Librarian")
                .get("success"));
        assertEquals(false, service.confirmPenaltySettlement("other", recordId, "Test Librarian")
                .get("success"));
        assertEquals(true, service.confirmPenaltySettlement("damage", recordId, "Test Librarian")
                .get("success"));

        Map<String, Object> settled = (Map<String, Object>) service.getTransactionHistory(studentId).stream()
                .filter(row -> recordId.equals(row.get("recordId"))).findFirst().orElseThrow();
        assertEquals("Paid", settled.get("paymentStatus"));
    }

    /** Exercises sign-in errors, rejected reservations, and a valid menu action in one session. */
    private static void testMenuRecovery() {
        LibraryService service = new LibraryService(new MemoryStorage());
        String id = "20261002";
        service.registerStudent(id, "Ruth Gonzales", "09123456789", true);
        String commands = "x\n1\nabc\n1\n" + id + "\ninvalid\n"
                + "3\n\n\nunknown\n3\n\n\nB001\n3\n\n\nB001\n"
                + "3\n\n\nB002\n3\n\n\nB003\n4\n0\n";
        java.io.PrintStream original = System.out;
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        try (java.util.Scanner input = new java.util.Scanner(commands);
             java.io.PrintStream capture = new java.io.PrintStream(output)) {
            System.setOut(capture);
            new LibraryConsole(input, service).run();
        } finally {
            System.setOut(original);
        }
        String log = output.toString();
        assertTrue(log.contains("Error: Choose 1, 2, or 0."));
        assertTrue(log.contains("Error: Student ID Number must be exactly 8 digits"));
        assertTrue(log.contains("Error: Choose a number from 0 to 11."));
        assertTrue(log.contains("Error: Book not found."));
        assertTrue(log.contains("Error: You have already reserved this book."));
        assertTrue(log.contains("Error: You have reached the reservation limit of 2"));
        assertTrue(log.contains("Active loans:"));
        assertTrue(log.contains("Goodbye."));
        assertEquals(2, service.getReservations(id).size());
    }

    private static void testConsoleJourney() {
        LibraryService service = new LibraryService(new MemoryStorage());
        String id = "20261001";
        String commands = "2\n" + id + "\nTest Reader\n1234567\n"
                + "2\n1984\nFiction\nB001\n6\nBRW-00001\n"
                + "3\nBrave\nFiction\nB002\n7\ninvalid\n7\ncancel\nRSV-00001\n"
                + "5\nBRW-00001\ninvalid\n5\nBRW-00001\nnone\n8\n9\n10\n11\n0\n";
        java.io.PrintStream original = System.out;
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        try (java.util.Scanner input = new java.util.Scanner(commands);
             java.io.PrintStream capture = new java.io.PrintStream(output)) {
            System.setOut(capture);
            new LibraryConsole(input, service).run();
        } finally {
            System.setOut(original);
        }
        String log = output.toString();
        for (String message : List.of("Welcome, Test Reader", "Borrowing extended", "Error: Enter cancel",
                "Error: Choose none", "Receipts:", "Transaction history:", "Penalties:", "Goodbye.")) {
            assertTrue(log.contains(message));
        }
        assertEquals("CANCELED", service.getReservations(id).get(0).get("status"));
        assertEquals("PENDING_RETURN", service.getBorrowedBooks(id).get(0).get("status"));
    }

    /** The first waiter incurs a fee on another loan before the requested copy returns. */
    private static void testBlockedWaiter() {
        LibraryService service = new LibraryService(new MemoryStorage());
        String owner = "20261001", first = "20261002", second = "20261003";
        for (String id : List.of(owner, first, second)) {
            service.registerStudent(id, "Test Reader", "1234567", true);
        }
        String loan = (String) service.borrowBook(owner, "B002").get("recordId");
        String other = (String) service.borrowBook(first, "B001").get("recordId");
        service.reserveOrThrow(first, "B002");
        String hold = (String) service.reserveOrThrow(second, "B002").get("reservationId");
        service.requestReturn(first, other);
        service.confirmReturn(other, "minor", "", "", "Tester");
        service.requestReturn(owner, loan);
        service.confirmReturn(loan, "none", "", "", "Tester");
        assertEquals("ACTIVE", service.getReservations(second).get(0).get("status"));
        assertEquals(1, service.getReservations(first).get(0).get("queuePosition"));
        service.confirmPenaltySettlement("damage", other, "Tester");
        service.cancelReservation(second, hold);
        assertEquals("ACTIVE", service.getReservations(first).get(0).get("status"));
    }

    private static void testReservationQueue() {
        MemoryStorage storage = new MemoryStorage();
        LibraryService service = new LibraryService(storage);
        String borrower = "20261001";
        String first = "20261002";
        String second = "20261003";
        for (String student : List.of(borrower, first, second)) {
            assertEquals(true, service.registerStudent(student, "Ruth Gonzales", "09123456789", true)
                    .get("success"));
        }

        String book = "B002";
        String loan = (String) service.borrowBook(borrower, book).get("recordId");
        assertTrue(loan != null);
        assertEquals(false, service.borrowBook(first, book).get("success"));
        Map<String, Object> firstRequest = service.createReservation(first, book);
        Map<String, Object> secondRequest = service.createReservation(second, book);
        String firstId = (String) firstRequest.get("reservationId");
        String secondId = (String) secondRequest.get("reservationId");
        assertEquals("WAITING", firstRequest.get("status"));
        assertEquals("", firstRequest.get("expiryDate"));
        assertEquals(1, firstRequest.get("queuePosition"));
        assertEquals(2, secondRequest.get("queuePosition"));
        assertEquals(false, service.createReservation(first, book).get("success"));
        assertEquals("ACTIVE", service.createReservation(first, "B001").get("status"));
        assertEquals(false, service.createReservation(first, "B003").get("success"));
        assertEquals(false, service.borrowReservedBook(first, firstId).get("success"));
        assertEquals(false, service.cancelReservation(borrower, firstId).get("success"));

        service = new LibraryService(storage);
        assertEquals(2, service.getReservations(second).get(0).get("queuePosition"));
        assertEquals(true, service.returnBook(borrower, loan, "none").get("success"));
        assertEquals(true, service.confirmReturn(loan, "none", "", "", "Test Librarian")
                .get("success"));
        assertEquals("ACTIVE", service.getReservations(first).get(0).get("status"));
        assertEquals(LocalDate.now().plusDays(7).toString(),
                service.getReservations(first).get(0).get("expiryDate"));
        assertEquals(1, service.getReservations(second).get(0).get("queuePosition"));
        assertEquals(false, service.borrowBook(borrower, book).get("success"));
        assertEquals(true, service.cancelReservation(first, firstId).get("success"));
        assertEquals("ACTIVE", service.getReservations(second).get(0).get("status"));
        assertEquals(true, service.borrowReservedBook(second, secondId).get("success"));
        assertEquals(0, service.getBook(book).getAvailableCopies());
    }

    private static void testQueueCapacityEdgeCases() {
        MemoryStorage storage = new MemoryStorage();
        LibraryService service = new LibraryService(storage);
        String first = "20261001";
        String second = "20261002";
        for (String student : List.of(first, second)) {
            assertEquals(true, service.registerStudent(student, "Ruth Gonzales", "09123456789", true)
                    .get("success"));
        }

        String hold = (String) service.createReservation(first, "B001").get("reservationId");
        assertEquals(1, service.getBook("B001").getAvailableCopies());
        assertEquals(true, service.borrowReservedBook(first, hold).get("success"));
        assertEquals(1, service.getBook("B001").getAvailableCopies());
        assertEquals(true, service.borrowBook(first, "B003").get("success"));
        assertEquals(false, service.borrowBook(first, "B001").get("success"));
        hold = (String) service.createReservation(first, "B002").get("reservationId");
        assertEquals(false, service.borrowReservedBook(first, hold).get("success"));

        String waiting = (String) service.createReservation(second, "B002").get("reservationId");
        assertEquals(true, service.cancelReservation(second, waiting).get("success"));
        assertEquals(0, service.getBook("B002").getAvailableCopies());
        assertEquals(1, service.createReservation(second, "B002").get("queuePosition"));

        String expiredHold = hold;
        LocalDate today = LocalDate.now();
        assertTrue(!new StandardReservationPolicy().hasExpired(today, today));
        storage.lines = storage.lines.stream()
                .map(line -> line.startsWith("RESERVE|" + expiredHold + "|")
                        ? line.replace(today.toString(), today.minusDays(8).toString())
                              .replace(today.plusDays(7).toString(), today.minusDays(1).toString())
                        : line)
                .collect(Collectors.toUnmodifiableList());
        service = new LibraryService(storage);
        assertEquals("EXPIRED", service.getReservations(first).get(1).get("status"));
        assertEquals(50, service.getReservations(first).get(1).get("expiredPenalty"));
        assertTrue(service.borrowingBlockedReason(first).contains("expired"));
        assertEquals(true, service.confirmPenaltySettlement("expired", expiredHold, "Tester").get("success"));
        assertEquals(null, service.borrowingBlockedReason(first));
        assertEquals("ACTIVE", service.getReservations(second).get(1).get("status"));
        String promoted = (String) service.getReservations(second).get(1).get("reservationId");
        String loan = (String) service.borrowReservedBook(second, promoted).get("recordId");
        assertTrue(loan != null);
        String third = "20261003";
        service.registerStudent(third, "Ruth Gonzales", "09123456789", true);
        assertEquals("WAITING", service.createReservation(third, "B002").get("status"));
        assertEquals(false, service.markBookAsLost(second, loan).get("success"));
        storage.lines = storage.lines.stream().map(line -> {
            String[] fields = FileStorage.splitRecord(line);
            if (fields.length > 5 && "BORROW".equals(fields[0]) && loan.equals(fields[1])) {
                fields[4] = today.minusDays(6).toString();
                fields[5] = today.minusDays(2).toString();
                return String.join("|", fields);
            }
            return line;
        }).collect(Collectors.toUnmodifiableList());
        service = new LibraryService(storage);
        assertEquals(false, service.confirmLost(loan, "Tester").get("success"));
        assertEquals(false, service.borrowBook(second, "B001").get("success"));
        assertEquals(false, service.createReservation(second, "B001").get("success"));
        storage.lines = storage.lines.stream().map(line -> line.startsWith("BORROW|" + loan + "|")
                ? line.replace(today.minusDays(2).toString(), today.minusDays(3).toString()) : line).collect(Collectors.toUnmodifiableList());
        service = new LibraryService(storage);
        assertEquals(1, ((List<?>) service.getStaffOverview().get("pendingLostConfirmations")).size());
        assertEquals(true, service.confirmLost(loan, "Test Librarian").get("success"));
        assertEquals(false, service.confirmLost(loan, "Test Librarian").get("success"));
        String saved = storage.lines.stream().filter(line -> line.startsWith("BORROW|" + loan + "|"))
                .findFirst().orElseThrow();
        String[] fields = FileStorage.splitRecord(saved);
        assertEquals("60", fields[11]);
        assertEquals("1000", fields[14]);

        // Simulate two days passing after assessment without changing the machine clock.
        fields[15] = today.minusDays(2).toString();
        fields[25] = fields[15];
        storage.lines = storage.lines.stream()
                .map(line -> line.equals(saved) ? String.join("|", fields) : line)
                .collect(Collectors.toUnmodifiableList());
        service = new LibraryService(storage);
        assertEquals(true, service.confirmPenaltySettlement("overdue", loan, "Tester").get("success"));
        assertEquals(false, service.confirmPenaltySettlement("overdue", loan, "Tester").get("success"));
        assertEquals(false, service.borrowBook(second, "B001").get("success"));
        assertEquals(true, service.confirmPenaltySettlement("lost", loan, "Tester").get("success"));
        assertEquals(false, service.createReservation(second, "B001").get("success"));
        Map<String, Object> history = service.getTransactionHistory(second).stream()
                .filter(row -> loan.equals(row.get("recordId"))).findFirst().orElseThrow();
        assertEquals(10, history.get("dailyUnpaidFee"));
        assertEquals("LOST", history.get("status"));
        assertEquals(true, service.confirmPenaltySettlement("daily", loan, "Tester").get("success"));
        assertEquals(false, service.confirmPenaltySettlement("daily", loan, "Tester").get("success"));
        service = new LibraryService(storage);
        assertEquals(null, service.borrowingBlockedReason(second));
        assertEquals(0, service.getBook("B002").getTotalCopies());
        assertEquals(true, service.borrowBook(second, "B001").get("success"));
        assertEquals(0, ((List<?>) service.getStaffOverview().get("pendingLostConfirmations")).size());
        assertEquals("CANCELED", service.getReservations(third).get(0).get("status"));
        assertEquals(false, service.createReservation(third, "B002").get("success"));
    }

    private static void testRegistrationAndSessions() {
        RegistrationPolicy policy = new StandardRegistrationPolicy();
        String id = "20261234", name = "Anne-Marie O'Neil", phone = "1234567";
        for (String invalid : new String[]{null, " ", "1234567", "123456789", "1234567A"}) {
            assertTrue(policy.rejectionReason(invalid, name, phone, true) != null);
        }
        for (String invalid : new String[]{null, " ", "Anne", "A Lee", "Anne 3Lee", "Anne -Lee"}) {
            assertTrue(policy.rejectionReason(id, invalid, phone, true) != null);
        }
        for (String invalid : new String[]{null, " ", "123456", "1234567x"}) {
            assertTrue(policy.rejectionReason(id, name, invalid, true) != null);
        }
        assertEquals(null, policy.rejectionReason(id, name, "+63 (912) 345-6789", true));
        LibraryService service = new LibraryService(new MemoryStorage());
        assertEquals(false, service.registerStudent(id, name, phone, false).get("success"));
        assertEquals(false, service.loginStudent(id).get("success"));
        assertInvalid(() -> service.createSession(id));
        Map<String, Object> account = service.registerStudent(id, name, phone, true);
        assertEquals(true, account.get("success"));
        assertEquals(false, service.registerStudent(id, "Other Reader", phone, true).get("success"));
        assertEquals(name, service.loginStudent(id).get("fullName"));
        String token = (String) account.get("token");
        assertEquals(id, service.studentIdForToken(token));
        service.destroySession(token);
        assertEquals(null, service.studentIdForToken(token));
    }

    private static void testOwnershipAndStateChanges() {
        LibraryService service = new LibraryService(new MemoryStorage());
        String owner = "20261001", other = "20261002";
        for (String id : List.of(owner, other)) {
            assertEquals(true, service.registerStudent(id, "Test Reader", "1234567", true).get("success"));
        }
        assertTrue(service.listBooks("1984", "Fiction").stream().anyMatch(b -> "B001".equals(b.get("bookId"))));
        assertTrue(service.listBooks("orwell", "").stream().anyMatch(b -> "B001".equals(b.get("bookId"))));
        assertTrue(service.listBooks("1984", "Nonexistent").isEmpty());
        assertEquals(false, service.borrowBook(owner, "missing").get("success"));
        Map<String, Object> loan = service.borrowBook(owner, "B001");
        String record = (String) loan.get("recordId");
        String receipt = (String) loan.get("receiptNo");
        assertEquals(false, service.getReceipt(other, receipt).get("success"));
        assertEquals(false, service.extendBorrowing(other, record).get("success"));
        assertEquals(false, service.requestReturn(other, record).get("success"));
        assertTrue(service.getTransactionHistory(other).isEmpty());
        assertTrue(service.getReceipts(other).isEmpty());
        assertEquals(false, service.confirmReturn(record, "none", "", "", "Staff").get("success"));
        assertEquals(true, service.requestReturn(owner, record).get("success"));
        assertEquals(false, service.requestReturn(owner, record).get("success"));
        assertEquals(false, service.extendBorrowing(owner, record).get("success"));
        assertEquals(false, service.confirmLost(record, "Staff").get("success"));
        assertEquals(false, service.confirmReturn(record, "none", "1.50", "Repair", "Staff").get("success"));
        assertEquals(1, service.getBook("B001").getAvailableCopies());
        assertEquals(true, service.confirmReturn(record, "none", "", "", "Staff").get("success"));
        assertEquals(false, service.confirmReturn(record, "none", "", "", "Staff").get("success"));
        assertEquals(false, service.requestReturn(owner, record).get("success"));
        assertEquals(2, service.getBook("B001").getAvailableCopies());
        assertEquals("RETURNED", service.getReceipts(owner).get(0).get("status"));
        assertTrue(service.getBorrowedBooks(owner).isEmpty());
        for (String kind : List.of("damage", "overdue", "other", "lost", "daily", "unknown")) {
            assertEquals(false, service.confirmPenaltySettlement(kind, record, "Staff").get("success"));
        }

        String hold = (String) service.reserveOrThrow(owner, "B002").get("reservationId");
        assertEquals(false, service.borrowReservedBook(other, hold).get("success"));
        assertEquals(true, service.cancelReservation(owner, hold).get("success"));
        assertEquals(false, service.cancelReservation(owner, hold).get("success"));
        assertEquals(false, service.borrowReservedBook(owner, hold).get("success"));
        assertEquals(1, service.getBook("B002").getAvailableCopies());
        String next = (String) service.reserveOrThrow(owner, "B002").get("reservationId");
        assertEquals(true, service.borrowReservedBook(owner, next).get("success"));
        assertEquals(false, service.borrowReservedBook(owner, next).get("success"));
        assertEquals(false, service.cancelReservation(owner, next).get("success"));
        assertEquals(1, service.getBorrowedBooks(owner).size());
    }

    /** Fixed dates make the final extension day and overdue calculations repeatable. */
    private static void testPolicyBoundaries() {
        BorrowingPolicy loans = new StandardBorrowingPolicy();
        PenaltyPolicy fees = new StandardPenaltyPolicy();
        LocalDate due = LocalDate.of(2028, 2, 29);
        BorrowingRecord loan = new BorrowingRecord();
        loan.setBorrowDate(due.minusDays(3).toString());
        loan.setDueDate(due.toString());
        loan.setStatus(BorrowingRecord.Status.ACTIVE);
        assertEquals(0, fees.overdueDays(loan, due.minusDays(1)));
        assertEquals(0, fees.overdueDays(loan, due));
        assertEquals(20, fees.overdueCharge(fees.overdueDays(loan, due.plusDays(1))));
        assertEquals(100, fees.overdueCharge(fees.overdueDays(loan, due.plusDays(5))));
        assertEquals(null, loans.extensionRejection(loan, fees, due.plusDays(2)));
        assertEquals(LocalDate.of(2028, 3, 2), loans.extendedDueDate(loan));
        assertTrue(loans.extensionRejection(loan, fees, due.plusDays(3)) != null);
        loan.setExtended(true);
        assertTrue(loans.extensionRejection(loan, fees, due) != null);
        loan.setReturnDate(due.plusDays(2).toString());
        loan.setStatus(BorrowingRecord.Status.RETURNED);
        assertEquals(2, fees.overdueDays(loan, due.plusMonths(1)));
        loan.setDamagePenalty(50);
        loan.setPenaltyAssessedDate(due.toString());
        assertEquals(0, loan.currentDailyUnpaidFee(due));
        assertEquals(15, loan.currentDailyUnpaidFee(due.plusDays(3)));
        loan.freezeDailyFee(due.plusDays(3));
        loan.setDamagePaid(true);
        assertEquals(15, loan.currentDailyUnpaidFee(due.plusDays(3)));
        loan.setDailyFeeBalance(0);
        assertEquals(0, loan.currentDailyUnpaidFee(due.plusDays(4)));
        assertInvalid(() -> fees.damageCharge("unknown"));
        assertInvalid(() -> loan.setDailyFeeBalance(-1));

        ReservationPolicy holds = new StandardReservationPolicy();
        assertTrue(!holds.canPromote(0, () -> { throw new AssertionError("No copy available"); }));
        assertTrue(!holds.canPromote(1, () -> false));
        assertTrue(holds.canPromote(1, () -> true));
        assertTrue(!holds.hasExpired(due, due));
        assertTrue(holds.hasExpired(due, due.plusDays(1)));
    }

    /** Test-only rule: move a Saturday or Sunday pickup deadline to Monday. */
    private static final class WeekdayPickupPolicy implements ReservationPolicy {
        private final ReservationPolicy standard = new StandardReservationPolicy();

        @Override public int maxActiveReservations() { return standard.maxActiveReservations(); }

        @Override public LocalDate expiryDate(LocalDate reservedOn) {
            LocalDate deadline = standard.expiryDate(reservedOn);
            while (deadline.getDayOfWeek().getValue() > 5) deadline = deadline.plusDays(1);
            return deadline;
        }

        @Override public boolean hasExpired(LocalDate expiry, LocalDate today) {
            return standard.hasExpired(expiry, today);
        }
    }

    private static void testWeekdayPickupRule() {
        ReservationPolicy standard = new StandardReservationPolicy();
        ReservationPolicy weekdays = new WeekdayPickupPolicy();
        LocalDate saturday = LocalDate.of(2026, 12, 19);
        LocalDate monday = LocalDate.of(2026, 12, 28);
        assertEquals(monday, weekdays.expiryDate(saturday));
        assertEquals(monday, weekdays.expiryDate(saturday.plusDays(1)));
        assertEquals(monday, weekdays.expiryDate(saturday.plusDays(2)));
        assertEquals(saturday.plusDays(7), standard.expiryDate(saturday));
        assertTrue(!weekdays.hasExpired(monday, monday));
        assertTrue(weekdays.hasExpired(monday, monday.plusDays(1)));

        LibraryService service = new LibraryService(new MemoryStorage(), new StandardBorrowingPolicy(),
                weekdays, new StandardPenaltyPolicy(), new StandardRegistrationPolicy());
        service.registerStudent("20261001", "Test Reader", "1234567", true);
        Map<String, Object> hold = service.reserveOrThrow("20261001", "B002");
        LocalDate start = LocalDate.parse((String) hold.get("reserveDate"));
        assertEquals(weekdays.expiryDate(start).toString(), hold.get("expiryDate"));
    }

    private static void testInjectedPolicies() {
        RegistrationPolicy standardRegistration = new StandardRegistrationPolicy();
        RegistrationPolicy registration = (id, name, phone, agreed) -> id.equals("20260001")
                ? "Registration is closed for this student."
                : standardRegistration.rejectionReason(id, name, phone, agreed);
        ReservationPolicy reservation = new ReservationPolicy() {
            @Override
            public int maxActiveReservations() {
                return 1;
            }

            @Override
            public LocalDate expiryDate(LocalDate reservedOn) {
                return reservedOn.plusDays(4);
            }

            @Override
            public boolean hasExpired(LocalDate expiry, LocalDate today) {
                return today.isAfter(expiry);
            }
        };
        LibraryService service = new LibraryService(new MemoryStorage(), new StandardBorrowingPolicy(),
                reservation, new StandardPenaltyPolicy(), registration);
        assertEquals("Registration is closed for this student.", service.registerStudent(
                "20260001", "Ruth Gonzales", "09123456789", true).get("message"));
        assertEquals(true, service.registerStudent("20261234", "Ruth Gonzales",
                "09123456789", true).get("success"));

        Map<String, Object> first = service.createReservation("20261234", "B001");
        assertEquals(true, first.get("success"));
        LocalDate reservedOn = LocalDate.parse((String) first.get("reserveDate"));
        assertEquals(reservedOn.plusDays(4).toString(), first.get("expiryDate"));
        assertEquals(false, service.createReservation("20261234", "B002").get("success"));
        assertEquals(1, service.getProfile("20261234").get("maxReservations"));
    }


    private static void testPolymorphicCheckpoint() {
        MemoryStorage storage = new MemoryStorage();
        storage.lines = List.of(
                "STUDENT|20261234|Ruth Gonzales|09123456789|true|2026-11-27T10:00:00",
                "BOOK|B001|Sample Book|A. Writer|Fiction|A\\pB|#123ABC|AVAILABLE|2",
                "BORROW|BR001|20261234|B001|2026-11-20|2026-11-23|false||LOST|none|0|0|RC001|true|1000|2026-11-23|false",
                "RESERVE|RS001|20261234|B001|2026-11-20|2026-11-27|EXPIRED|50|false",
                "RECEIPT|RC001|20261234|Ruth Gonzales|B001|Sample Book|A. Writer|2026-11-20T10:00:00|2026-11-23|3 days|LOST|",
                "COUNTER|1|1|1",
                "FUTURE|ignored");
        LibraryService service = new LibraryService(storage);
        assertEquals(false, service.payPenalty("20260000", "lost", "BR001").get("success"));
        assertEquals(true, service.confirmPenaltySettlement("lost", "BR001", "Test Librarian")
                .get("success"));
        assertEquals(true, service.confirmPenaltySettlement("expired", "RS001", "Test Librarian")
                .get("success"));

        for (String tag : List.of("STUDENT", "BOOK", "BORROW", "RESERVE", "RECEIPT")) {
            assertTrue(storage.lines.stream().anyMatch(line -> line.startsWith(tag + "|")));
        }
        assertTrue(storage.lines.contains(
                "BOOK|B001|Sample Book|A. Writer|Fiction|A\\pB|#123ABC|AVAILABLE|2|2"));
        List<String> saved = storage.lines;
        LibraryService reloaded = new LibraryService(storage);
        assertEquals(false, reloaded.confirmPenaltySettlement("lost", "BR001", "Test Librarian")
                .get("success"));
        assertEquals(false, reloaded.confirmPenaltySettlement("expired", "RS001", "Test Librarian")
                .get("success"));
        reloaded.persist();
        assertEquals(saved, storage.lines);
        assertEquals("{\"values\":[\"a\\nb\",true,3]}", LibraryServer.JsonUtil.toJson(
                Map.of("values", List.of("a\nb", true, 3))));
        System.out.println("Polymorphism checkpoint passed for five entity types and both penalty types.");
    }

    private static void testRequireText() {
        assertEquals("Ruth", Validation.requireText(" Ruth ", "Name"));
        assertInvalid(() -> Validation.requireText(null, "Name"));
        assertInvalid(() -> Validation.requireText("  ", "Name"));
    }

    private static void testStudentId() {
        assertEquals("20261234", Validation.requireStudentId("20261234"));
        assertInvalid(() -> Validation.requireStudentId("1234"));
        assertInvalid(() -> Validation.requireStudentId("1234567A"));
    }

    private static void testFullName() {
        assertEquals("Ruth Gonzales", Validation.requireFullName("Ruth Gonzales"));
        assertInvalid(() -> Validation.requireFullName("Ruth"));
        assertInvalid(() -> Validation.requireFullName("Ruth G0nzales"));
    }

    private static void testPhone() {
        assertEquals("+63 912 345 6789", Validation.requirePhone("+63 912 345 6789"));
        assertInvalid(() -> Validation.requirePhone("123456"));
        assertInvalid(() -> Validation.requirePhone("1234567abc"));
    }

    private static void testDatesAndTimestamp() {
        assertEquals("2026-11-27", Validation.requireDate("2026-11-27", "Date"));
        assertInvalid(() -> Validation.requireDate("2026-02-30", "Date"));
        assertInvalid(() -> Validation.requireDate("27/11/2026", "Date"));
        assertEquals("", Validation.optionalDate("  ", "Date"));
        assertInvalid(() -> Validation.optionalDate("not-a-date", "Date"));
        assertEquals("2026-11-27T10:30:00",
                Validation.requireTimestamp("2026-11-27T10:30:00", "Timestamp"));
        assertInvalid(() -> Validation.requireTimestamp("not-a-timestamp", "Timestamp"));
    }

    private static void testValuesAndNumbers() {
        assertEquals(0, Validation.requireNonNegative(0, "Count"));
        assertInvalid(() -> Validation.requireNonNegative(-1, "Count"));
        assertEquals("book", Validation.requireValue("book", "Book"));
        assertInvalid(() -> Validation.requireValue(null, "Book"));
    }

    private static void testOrderedDates() {
        Validation.requireOrderedDates("2026-11-01", "2026-11-02", "Dates are out of order.");
        assertInvalid(() -> Validation.requireOrderedDates(
                "2026-11-02", "2026-11-01", "Dates are out of order."));
    }

    private static void assertInvalid(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            passed++;
            return;
        }
        throw new AssertionError("Expected IllegalArgumentException.");
    }

    private static void assertTrue(boolean value) {
        if (!value) throw new AssertionError("Expected condition to be true.");
        passed++;
    }

    private static void assertEquals(Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("Expected <" + expected + "> but got <" + actual + ">.");
        }
        passed++;
    }

    /** Simulates save and reload without changing library data files. */
    private static final class MemoryStorage implements LibraryStorage {
        private List<String> lines = List.of();

        @Override
        public synchronized List<String> readAllLines() {
            return lines;
        }

        @Override
        public synchronized void saveAll(StringBuilder content) {
            lines = List.of(content.toString().split("\\R", -1));
        }
    }

}
