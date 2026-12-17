import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Central business-logic layer for the Online Library System.
 * It owns the in-memory library state, applies borrowing and penalty rules,
 * and persists each transaction through LibraryStorage.
 */

public class LibraryService {

    private final BorrowingPolicy borrowingPolicy;
    private final ReservationPolicy reservationPolicy;
    private final PenaltyPolicy penaltyPolicy;
    private final RegistrationPolicy registrationPolicy;

    private final LibraryStorage storage;

    // ----- in-memory state -----------------------------------------------
    private final Map<String, Student>          students     = new LinkedHashMap<>();
    private final Map<String, Book>             books        = new LinkedHashMap<>();
    private final Map<String, BorrowingRecord>  borrowings   = new LinkedHashMap<>();
    private final Map<String, Reservation>      reservations = new LinkedHashMap<>();
    private final Map<String, DigitalReceipt>   receipts     = new LinkedHashMap<>();

    // ----- sequence counters (persisted) ---------------------------------
    private int borrowSeq     = 0;
    private int receiptSeq    = 0;
    private int reservationSeq = 0;

    // ----- session tokens (in-memory only, NOT persisted) ----------------
    private final Map<String, String> sessions = new HashMap<>(); // token -> studentId

    public LibraryService(LibraryStorage storage) {
        this(storage, new StandardBorrowingPolicy(), new StandardReservationPolicy(),
                new StandardPenaltyPolicy(), new StandardRegistrationPolicy());
    }

    public LibraryService(LibraryStorage storage, BorrowingPolicy borrowingPolicy,
                          ReservationPolicy reservationPolicy, PenaltyPolicy penaltyPolicy,
                          RegistrationPolicy registrationPolicy) {
        this.storage = storage;
        this.borrowingPolicy = Objects.requireNonNull(borrowingPolicy);
        this.reservationPolicy = Objects.requireNonNull(reservationPolicy);
        this.penaltyPolicy = Objects.requireNonNull(penaltyPolicy);
        this.registrationPolicy = Objects.requireNonNull(registrationPolicy);
        load();
        if (books.isEmpty()) {
            seedSampleBooks();
            persist();
        }
        if (storage.needsMigration()) persist();
        // On startup, expire any reservations whose pickup window has elapsed.
        checkAndExpireReservations();
    }

    // =====================================================================
    //  Persistence
    // =====================================================================
    private static final Map<String, BiConsumer<LibraryService, String[]>> RECORD_READERS = Map.of(
            "STUDENT", LibraryService::loadStudent,
            "BOOK", LibraryService::loadBook,
            "BORROW", LibraryService::loadBorrowing,
            "RESERVE", LibraryService::loadReservation,
            "RECEIPT", LibraryService::loadReceipt,
            "COUNTER", LibraryService::loadCounters);

    private void load() {
        int number = 0;
        try {
            for (String line : storage.readAllLines()) {
                number++;
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] fields = FileStorage.splitRecord(line);
                var reader = RECORD_READERS.get(fields[0]);
                if (reader != null) reader.accept(this, fields);
                else if (storage.needsMigration()) throw new IOException("Unknown legacy record");
            }
            validateLoadedRecords();
        } catch (IOException | IllegalArgumentException | java.time.DateTimeException e) {
            String where = number == 0 ? "" : " at record " + number;
            throw new java.io.UncheckedIOException("Cannot load library data" + where + ": "
                    + e.getMessage() + ". Check the file or restore a backup. No data was overwritten.",
                    new IOException(e));
        }
    }

    /** Reject missing links before startup can recalculate inventory or replace the snapshot. */
    private void validateLoadedRecords() throws IOException {
        if (borrowSeq < borrowings.size() || reservationSeq < reservations.size() || receiptSeq < receipts.size())
            throw new IOException("Stored counters are behind the saved transactions");
        for (BorrowingRecord loan : borrowings.values()) {
            DigitalReceipt receipt = receipts.get(loan.getReceiptNo());
            if (receipt == null || !students.containsKey(loan.getStudentId()) || !books.containsKey(loan.getBookId())
                    || !loan.getStudentId().equals(receipt.getStudentId())
                    || !loan.getBookId().equals(receipt.getBookId()))
                throw new IOException("Missing or inconsistent loan, receipt, student or book");
        }
        for (Reservation hold : reservations.values()) {
            if (!students.containsKey(hold.getStudentId()) || !books.containsKey(hold.getBookId()))
                throw new IOException("Missing student or book for a reservation");
        }
    }

    private static boolean storedFlag(String value) {
        if ("true".equalsIgnoreCase(value)) return true;
        if ("false".equalsIgnoreCase(value)) return false;
        throw new IllegalArgumentException("Expected a true/false value.");
    }

    private void loadStudent(String[] p) {
        Student s = new Student(
                p.length > 1 ? p[1] : "",
                p.length > 2 ? p[2] : "",
                p.length > 3 ? p[3] : "",
                p.length > 4 && storedFlag(p[4]),
                p.length > 5 ? p[5] : "");
        students.put(s.getStudentId(), s);
    }

    private void loadBook(String[] p) {
        Book b = new Book();
        b.setBookId(p.length > 1 ? p[1] : "");
        b.setTitle(p.length > 2 ? p[2] : "");
        b.setAuthor(p.length > 3 ? p[3] : "");
        b.setCategory(p.length > 4 ? p[4] : "");
        b.setDescription(p.length > 5 ? p[5] : "");
        b.setCoverColor(p.length > 6 ? p[6] : "#1f2937");
        b.setStatus(Book.statusFromString(p.length > 7 ? p[7] : "AVAILABLE"));
        b.setTotalCopies(p.length > 8 ? parseIntSafe(p[8]) : 1);
        // availableCopies defaults to totalCopies for old records that don't have it
        b.setAvailableCopies(p.length > 9 ? parseIntSafe(p[9]) : b.getTotalCopies());
        books.put(b.getBookId(), b);
    }

    private void loadBorrowing(String[] p) {
        BorrowingRecord r = new BorrowingRecord();
        r.setRecordId(p.length > 1 ? p[1] : "");
        r.setStudentId(p.length > 2 ? p[2] : "");
        r.setBookId(p.length > 3 ? p[3] : "");
        r.setBorrowDate(p.length > 4 ? p[4] : "");
        r.setDueDate(p.length > 5 ? p[5] : "");
        r.setExtended(p.length > 6 && storedFlag(p[6]));
        r.setLost(p.length > 13 && storedFlag(p[13]));
        r.setLostDate(p.length > 15 ? p[15] : "");
        r.setReturnDate(p.length > 7 ? p[7] : "");
        r.setStatus(BorrowingRecord.statusFromString(p.length > 8 ? p[8] : "ACTIVE"));
        r.setDamageCategory(p.length > 9 ? p[9] : "none");
        r.setDamagePenalty(p.length > 10 ? parseIntSafe(p[10]) : 0);
        r.setOverduePenalty(p.length > 11 ? parseIntSafe(p[11]) : 0);
        r.setReceiptNo(p.length > 12 ? p[12] : "");
        r.setLostPenalty(p.length > 14 ? parseIntSafe(p[14]) : 0);
        r.setPaidLost(p.length > 16 && storedFlag(p[16]));
        r.setOverduePaid(p.length > 18 && storedFlag(p[18]));
        r.setDamagePaid(p.length > 19 && storedFlag(p[19]));
        if (p.length > 20) r.recordSettlementHistory(p[20]);
        r.setReturnRequestDate(p.length > 21 ? p[21] : "");
        r.setPenaltyReason(p.length > 22 ? p[22] : "");
        r.setOtherPenalty(p.length > 23 ? parseIntSafe(p[23]) : 0);
        r.setOtherPaid(p.length > 24 && storedFlag(p[24]));
        r.setPenaltyAssessedDate(p.length > 25 ? p[25] : "");
        r.setDailyFeePaidThrough(p.length > 26 ? p[26] : "");
        r.setDailyFeeBalance(p.length > 27 ? parseIntSafe(p[27]) : 0);
        if (r.getPenaltyAssessedDate().isEmpty()
                && (r.getOverduePenalty() > 0 || r.getDamagePenalty() > 0 || r.getLostPenalty() > 0)) {
            r.setPenaltyAssessedDate(r.getStatus() == BorrowingRecord.Status.LOST
                    ? r.getLostDate() : r.getReturnDate());
        }
        String originalDueDate = p.length > 28 ? p[28] : "";
        if (originalDueDate.isEmpty()) {
            LocalDate due = parseDate(r.getDueDate());
            originalDueDate = r.isExtended() && due != null
                    ? due.minusDays(borrowingPolicy.extensionDays()).toString() : r.getDueDate();
        }
        r.setOriginalDueDate(originalDueDate);
        borrowings.put(r.getRecordId(), r);
    }

    private void loadReservation(String[] p) {
        Reservation r = new Reservation();
        r.setReservationId(p.length > 1 ? p[1] : "");
        r.setStudentId(p.length > 2 ? p[2] : "");
        r.setBookId(p.length > 3 ? p[3] : "");
        r.setReserveDate(p.length > 4 ? p[4] : "");
        r.setExpiryDate(p.length > 5 ? p[5] : "");
        r.setStatus(Reservation.statusFromString(p.length > 6 ? p[6] : "ACTIVE"));
        r.setExpiredPenalty(p.length > 7 ? parseIntSafe(p[7]) : 0);
        r.setPaidExpired(p.length > 8 && storedFlag(p[8]));
        if (p.length > 9) r.setSettlementHistory(p[9]);
        reservations.put(r.getReservationId(), r);
    }

    private void loadReceipt(String[] p) {
        DigitalReceipt d = new DigitalReceipt();
        d.setReceiptNo(p.length > 1 ? p[1] : "");
        d.setStudentId(p.length > 2 ? p[2] : "");
        d.setStudentName(p.length > 3 ? p[3] : "");
        d.setBookId(p.length > 4 ? p[4] : "");
        d.setBookTitle(p.length > 5 ? p[5] : "");
        d.setAuthor(p.length > 6 ? p[6] : "");
        d.setBorrowDateTime(p.length > 7 ? p[7] : "");
        d.setDueDate(p.length > 8 ? p[8] : "");
        d.setDuration(p.length > 9 ? p[9] : "");
        d.setStatus(p.length > 10 ? p[10] : "ACTIVE");
        d.setReturnDate(p.length > 11 ? p[11] : "");
        receipts.put(d.getReceiptNo(), d);
    }

    private void loadCounters(String[] p) {
        borrowSeq      = p.length > 1 ? parseIntSafe(p[1]) : 0;
        receiptSeq     = p.length > 2 ? parseIntSafe(p[2]) : 0;
        reservationSeq = p.length > 3 ? parseIntSafe(p[3]) : 0;
    }

    /** Save all records and ID counters as one snapshot. */
    public synchronized void persist() {
        StringBuilder sb = new StringBuilder();
        sb.append("# Online Library System - persistent data file\n");
        sb.append("# Format: TYPE|field1|field2|...\n");
        sb.append("# Special chars are escaped (see FileStorage).\n\n");

        appendStorageSection(sb, "STUDENT", students.values());

        appendStorageSection(sb, "BOOK", books.values());

        appendStorageSection(sb, "BORROW", borrowings.values());

        appendStorageSection(sb, "RESERVE", reservations.values());

        appendStorageSection(sb, "RECEIPT", receipts.values());

        sb.append("#COUNTERS\n");
        sb.append("COUNTER|").append(borrowSeq)
          .append('|').append(receiptSeq)
          .append('|').append(reservationSeq)
          .append('\n');

        try {
            storage.saveAll(sb);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException("Cannot save library data: " + e.getMessage(), e);
        }
    }

    private static void appendStorageSection(StringBuilder sb, String label,
                                             Iterable<? extends LibraryEntity> entities) {
        sb.append('#').append(label).append('\n');
        for (LibraryEntity entity : entities) {
            entity.appendStorageRecord(sb);
        }
        sb.append('\n');
    }

    private static int parseIntSafe(String s) {
        if (s == null || s.trim().isEmpty()) {
            throw new IllegalArgumentException("Expected a non-negative integer.");
        }
        try {
            return Validation.requireNonNegative(Integer.parseInt(s.trim()), "Stored numeric value");
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid stored integer: " + s, e);
        }
    }

    // =====================================================================
    //  Sample seed data
    // =====================================================================
    private void seedSampleBooks() {
        // ----- Fiction (3 copies each where noted) -----
        addBook("B001", "1984", "George Orwell", "Fiction",
                "A dystopian novel about totalitarian surveillance and thought control.",
                "#7c2d12", 2);
        addBook("B002", "Brave New World", "Aldous Huxley", "Fiction",
                "A dystopian vision of a future society engineered for happiness through conformity.",
                "#9a3412", 1);
        addBook("B003", "Pride and Prejudice", "Jane Austen", "Fiction",
                "A witty romance examining manners, marriage and social class in Regency England.",
                "#be123c", 2);
        addBook("B004", "To Kill a Mockingbird", "Harper Lee", "Fiction",
                "A powerful tale of racial injustice in the American South.",
                "#a16207", 1);
        addBook("B005", "The Great Gatsby", "F. Scott Fitzgerald", "Fiction",
                "A portrait of jazz-age ambition, wealth, and disillusionment.",
                "#15803d", 2);

        // ----- Science -----
        addBook("B006", "A Brief History of Time", "Stephen Hawking", "Science",
                "An accessible tour through cosmology, black holes and time.",
                "#1e40af", 2);
        addBook("B007", "Cosmos", "Carl Sagan", "Science",
                "A sweeping exploration of the universe and our place in it.",
                "#0e7490", 1);
        addBook("B008", "The Selfish Gene", "Richard Dawkins", "Science",
                "A gene-centred view of evolution that reshaped how we think about life.",
                "#155e75", 3);
        addBook("B009", "A Short History of Nearly Everything", "Bill Bryson", "Science",
                "An accessible journey through the major discoveries of modern science.",
                "#0c4a6e", 2);

        // ----- Programming -----
        addBook("B010", "Clean Code", "Robert C. Martin", "Programming",
                "A handbook of agile software craftsmanship and readable code.",
                "#166534", 2);
        addBook("B011", "Design Patterns", "Erich Gamma et al.", "Programming",
                "Reusable object-oriented design patterns catalogued by the Gang of Four.",
                "#14532d", 1);
        addBook("B012", "Introduction to Algorithms", "Cormen, Leiserson, Rivest, Stein", "Programming",
                "The standard textbook on algorithms and data structures.",
                "#3f6212", 3);
        addBook("B013", "Refactoring", "Martin Fowler", "Programming",
                "Improving the design of existing code through well-defined refactoring steps.",
                "#365314", 1);
        addBook("B014", "The Pragmatic Programmer", "Andrew Hunt & David Thomas", "Programming",
                "Practical advice for becoming a better, more thoughtful programmer.",
                "#166534", 2);

        // ----- Networking (NEW category) -----
        addBook("B015", "Computer Networking: A Top-Down Approach", "Kurose & Ross", "Networking",
                "A modern introduction to computer networks, from the application layer down to the physical layer.",
                "#0d9488", 2);
        addBook("B016", "TCP/IP Illustrated, Volume 1", "W. Richard Stevens", "Networking",
                "The definitive guide to the protocols that drive the Internet.",
                "#0f766e", 1);
        addBook("B017", "Network Warrior", "Gary A. Donahue", "Networking",
                "Practical, real-world advice for designing and troubleshooting networks.",
                "#115e59", 2);
        addBook("B018", "Cisco CCNA Routing and Switching", "Wendell Odom", "Networking",
                "The official certification guide for aspiring network engineers.",
                "#134e4a", 1);

        // ----- Astronomy (NEW category) -----
        addBook("B019", "Astronomy: A Beginner's Guide to the Universe", "Eric Chaisson & Steve McMillan", "Astronomy",
                "An inviting introduction to planets, stars, galaxies, and the cosmos.",
                "#4338ca", 2);
        addBook("B020", "The Universe in a Nutshell", "Stephen Hawking", "Astronomy",
                "A richly illustrated tour of the cutting edge of theoretical physics and cosmology.",
                "#3730a3", 1);
        addBook("B021", "Pale Blue Dot", "Carl Sagan", "Astronomy",
                "Reflections on humanity's place in the cosmos and the future of space exploration.",
                "#1e1b4b", 2);
        addBook("B022", "Astrophysics for People in a Hurry", "Neil deGrasse Tyson", "Astronomy",
                "A compact, witty guide to the universe for readers short on time.",
                "#312e81", 3);

        // ----- History -----
        addBook("B023", "1491", "Charles C. Mann", "History",
                "New revelations of the Americas before Columbus arrived.",
                "#92400e", 1);
        addBook("B024", "Guns, Germs, and Steel", "Jared Diamond", "History",
                "How geography shaped the fates of human societies.",
                "#78350f", 2);
        addBook("B025", "Sapiens", "Yuval Noah Harari", "History",
                "A brief history of humankind from foraging to the modern age.",
                "#a16207", 3);
        addBook("B026", "The Silk Roads", "Peter Frankopan", "History",
                "A reassessment of world history through the lens of the networks connecting East and West.",
                "#854d0e", 1);

        // ----- Philosophy -----
        addBook("B027", "Beyond Good and Evil", "Friedrich Nietzsche", "Philosophy",
                "A philosophical investigation of morality and the will to truth.",
                "#6b21a8", 2);
        addBook("B028", "Meditations", "Marcus Aurelius", "Philosophy",
                "Stoic reflections from a Roman emperor's private notebook.",
                "#7e22ce", 1);
        addBook("B029", "The Republic", "Plato", "Philosophy",
                "A foundational dialogue on justice, the soul, and the ideal state.",
                "#581c87", 2);
        addBook("B030", "Tao Te Ching", "Laozi", "Philosophy",
                "A classic Chinese text on harmony, simplicity, and the nature of the Tao.",
                "#86198f", 1);

        // ----- Psychology -----
        addBook("B031", "Emotional Intelligence", "Daniel Goleman", "Psychology",
                "Why EQ can matter more than IQ, with practical guidance for developing it.",
                "#be185d", 2);
        addBook("B032", "Flow: The Psychology of Optimal Experience", "Mihaly Csikszentmihalyi", "Psychology",
                "How happiness and fulfilment arise from full engagement in challenging activity.",
                "#9d174d", 1);
        addBook("B033", "Influence: The Psychology of Persuasion", "Robert Cialdini", "Psychology",
                "The classic study of the six universal principles that move people to say yes.",
                "#831843", 3);
        addBook("B034", "Man's Search for Meaning", "Viktor Frankl", "Psychology",
                "A psychiatrist's account of survival in Nazi concentration camps and the case for logotherapy.",
                "#9f1239", 1);
        addBook("B035", "Mindset: The New Psychology of Success", "Carol Dweck", "Psychology",
                "How a growth mindset unlocks achievement, contrasted with a fixed mindset.",
                "#a21caf", 2);
        addBook("B036", "Predictably Irrational", "Dan Ariely", "Psychology",
                "How hidden forces shape our everyday decisions in surprising and predictable ways.",
                "#c026d3", 1);
        addBook("B037", "Thinking, Fast and Slow", "Daniel Kahneman", "Psychology",
                "A landmark tour of the two systems that drive human thought: fast intuition and slow reasoning.",
                "#a21caf", 2);
        addBook("B038", "The Power of Habit", "Charles Duhigg", "Psychology",
                "Why habits exist and how they can be changed to transform business and life.",
                "#be185d", 1);

        // ----- Filipino (NEW category) -----
        addBook("B039", "Noli Me Tangere", "Jose Rizal", "Filipino",
                "Rizal's masterpiece exposing the abuses of Spanish colonial rule in the Philippines.",
                "#b91c1c", 3);
        addBook("B040", "El Filibusterismo", "Jose Rizal", "Filipino",
                "The sequel to Noli Me Tangere, following Simoun's campaign of vengeance and reform.",
                "#991b1b", 2);
        addBook("B041", "Ibong Adarna", "Anonymous (Traditional)", "Filipino",
                "A classic Filipino epic about three princes and a magical bird whose song heals the sick.",
                "#dc2626", 2);
        addBook("B042", "Florante at Laura", "Francisco Balagtas", "Filipino",
                "A masterpiece of Tagalog poetry weaving love, justice, and political allegory.",
                "#b45309", 1);
        addBook("B043", "Mga Kwento ni Lola Basyang", "Severino Reyes", "Filipino",
                "Beloved Filipino fairy tales full of magic, morality, and adventure.",
                "#c2410c", 2);
        addBook("B044", "Banaag at Sikat", "Lope K. Santos", "Filipino",
                "A seminal Tagalog novel that helped shape Filipino labor and socialist thought.",
                "#a16207", 1);
    }

    private void addBook(String id, String title, String author, String cat,
                         String desc, String color, int copies) {
        Book b = new Book(id, title, author, cat, desc, color, Book.Status.AVAILABLE,
                copies, copies);
        books.put(id, b);
    }

    // =====================================================================
    //  Session management (very simple - see README for limitations)
    // =====================================================================
    public synchronized String createSession(String studentId) {
        String id = Validation.requireStudentId(studentId);
        if (!students.containsKey(id)) {
            throw new IllegalArgumentException("Cannot create a session for an unregistered student.");
        }
        String token = UUID.randomUUID().toString().replace("-", "");
        sessions.put(token, id);
        return token;
    }

    public synchronized String studentIdForToken(String token) {
        if (token == null) return null;
        return sessions.get(token);
    }

    public synchronized void destroySession(String token) {
        if (token != null) sessions.remove(token);
    }

    // =====================================================================
    //  Registration / login
    // =====================================================================
    public synchronized Map<String, Object> registerStudent(String studentId, String fullName,
                                                             String phone, boolean agreed) {
        Map<String, Object> res = new LinkedHashMap<>();
        String registrationError = registrationPolicy.rejectionReason(studentId, fullName, phone, agreed);
        if (registrationError != null) return error(res, registrationError);
        Student s;
        try {
            s = new Student(studentId, fullName, phone, agreed, nowIso());
        } catch (IllegalArgumentException ex) {
            return error(res, ex.getMessage());
        }
        String id = s.getStudentId();
        if (students.containsKey(id)) {
            return error(res, "A student with ID '" + id + "' is already registered. Please log in instead.");
        }
        students.put(id, s);
        persist();

        String token = createSession(id);
        res.put("success", true);
        res.put("token", token);
        res.put("studentId", id);
        res.put("fullName", s.getFullName());
        return res;
    }

    /** Console registration uses the demo's existing implicit terms acceptance. */
    public Map<String, Object> registerConsoleStudent(String studentId, String fullName,
                                                       String phone) {
        return registerStudent(studentId, fullName, phone, true);
    }

    public synchronized Map<String, Object> loginStudent(String studentId) {
        Map<String, Object> res = new LinkedHashMap<>();
        if (studentId == null || studentId.trim().isEmpty()) {
            return error(res, "Student ID Number is required.");
        }
        String id = studentId.trim();
        // Apply the same 8-digit format rule on login for clarity.
        if (!id.matches("\\d{8}")) {
            return error(res, "Student ID Number must be exactly 8 digits "
                    + "(numbers only, e.g. 20231234).");
        }
        Student s = students.get(id);
        if (s == null) {
            return error(res, "No account found for Student ID '" + id
                    + "'. Please register first.");
        }
        String token = createSession(id);
        res.put("success", true);
        res.put("token", token);
        res.put("studentId", id);
        res.put("fullName", s.getFullName());
        return res;
    }

    // =====================================================================
    //  Book catalog
    // =====================================================================
    public synchronized List<Map<String, Object>> listBooks(String search, String category) {
        // First, expire any reservations that have overstayed their 1-week window.
        // This refreshes book availability for the catalog view.
        checkAndExpireReservations();

        List<Map<String, Object>> result = new ArrayList<>();
        String q = search == null ? "" : search.trim().toLowerCase();
        String c = category == null ? "" : category.trim().toLowerCase();
        for (Book b : books.values()) {
            if (!q.isEmpty()) {
                String hay = (b.getTitle() + " " + b.getAuthor() + " " + b.getCategory())
                        .toLowerCase();
                if (!hay.contains(q)) continue;
            }
            if (!c.isEmpty() && !"all".equals(c)
                    && !b.getCategory().toLowerCase().equals(c)) {
                continue;
            }
            result.add(bookToView(b));
        }
        // Sort the result alphabetically by title (A-Z), case-insensitive.
        result.sort((a, b1) -> {
            String ta = String.valueOf(a.getOrDefault("title", "")).toLowerCase();
            String tb = String.valueOf(b1.getOrDefault("title", "")).toLowerCase();
            return ta.compareTo(tb);
        });
        return result;
    }

    public synchronized Book getBook(String bookId) {
        checkAndExpireReservations();
        return books.get(bookId);
    }

    public synchronized List<String> listCategories() {
        List<String> cats = new ArrayList<>();
        for (Book b : books.values()) {
            if (!cats.contains(b.getCategory())) cats.add(b.getCategory());
        }
        Collections.sort(cats);
        return cats;
    }

    /**
     * Build the JSON-safe view of a book. When the book has at least one
     * active borrowing, the expected return date (i.e. the soonest due
     * date among the active borrowings on this book), whether that
     * borrowing has been extended, and the number of overdue days are
     * also exposed so any user browsing the catalog can see when the
     * book is expected back.
     */
    private Map<String, Object> bookToView(Book b) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("bookId", b.getBookId());
        v.put("title", b.getTitle());
        v.put("author", b.getAuthor());
        v.put("category", b.getCategory());
        v.put("description", b.getDescription());
        v.put("coverColor", b.getCoverColor());
        v.put("status", b.getStatus().name());
        v.put("totalCopies", b.getTotalCopies());
        v.put("availableCopies", b.getAvailableCopies());

        // For BORROWED books, surface the soonest expected return date
        // among the active borrowings on this book, plus extended/overdue info.
        String expectedReturnDate = "";
        boolean isExtended = false;
        int daysOverdue = 0;
        for (BorrowingRecord r : borrowings.values()) {
            if (!r.getBookId().equals(b.getBookId())) continue;
            if (r.getStatus() != BorrowingRecord.Status.ACTIVE
                    && r.getStatus() != BorrowingRecord.Status.PENDING_RETURN) continue;
            // Pick the soonest due date (the one most likely to free up next).
            if (expectedReturnDate.isEmpty() || r.getDueDate().compareTo(expectedReturnDate) < 0) {
                expectedReturnDate = r.getDueDate();
                isExtended = r.isExtended();
                daysOverdue = penaltyPolicy.overdueDays(r, LocalDate.now());
            }
        }
        v.put("expectedReturnDate", expectedReturnDate);
        v.put("isExtended", isExtended);
        v.put("daysOverdue", daysOverdue);
        return v;
    }

    // =====================================================================
    //  Borrowing
    // =====================================================================
    public synchronized Map<String, Object> borrowBook(String studentId, String bookId) {
        Map<String, Object> res = new LinkedHashMap<>();
        Student s = students.get(studentId);
        if (s == null) return error(res, "Student not found.");
        Book b = books.get(bookId);
        if (b == null) return error(res, "Book not found.");

        // Refresh reservation expiries before checking anything else.
        checkAndExpireReservations();

        // Block users who still have unreturned overdue books or unpaid penalties.
        String blockReason = borrowingBlockedReason(studentId);
        if (blockReason != null) return error(res, blockReason);

        // The book must have at least one copy available.
        if (b.getAvailableCopies() <= 0) {
            return error(res, "This book is currently " + b.getStatus().name().toLowerCase()
                    + " and no copies are available for borrowing.");
        }

        // Rule: max 2 ACTIVE borrowings per student. Reservations do NOT
        // count toward this limit because the reserved book has not yet
        // been actually borrowed.
        if (countActiveBorrowings(studentId) >= borrowingPolicy.maxActiveBorrowings()) {
            return error(res, "You have reached the borrowing limit of "
                    + borrowingPolicy.maxActiveBorrowings() + " active books. Please return one before borrowing another.");
        }

        // Create the record + receipt
        String recordId = nextBorrowId();
        String receiptNo = nextReceiptNo();
        String borrowDate = todayIso();
        String dueDate = todayPlusDays(borrowingPolicy.initialDays());
        String borrowDateTime = nowIso();

        BorrowingRecord rec = new BorrowingRecord();
        rec.setRecordId(recordId);
        rec.setStudentId(studentId);
        rec.setBookId(bookId);
        rec.setBorrowDate(borrowDate);
        rec.setDueDate(dueDate);
        rec.setOriginalDueDate(dueDate);
        rec.setExtended(false);
        rec.setReturnDate("");
        rec.setStatus(BorrowingRecord.Status.ACTIVE);
        rec.setDamageCategory("none");
        rec.setDamagePenalty(0);
        rec.setOverduePenalty(0);
        rec.setReceiptNo(receiptNo);
        rec.setLost(false);
        rec.setLostPenalty(0);
        rec.setLostDate("");
        rec.setPaidLost(false);
        rec.setOverduePaid(false);
        rec.setDamagePaid(false);
        rec.setOtherPenalty(0);
        rec.setOtherPaid(false);
        borrowings.put(recordId, rec);

        DigitalReceipt receipt = new DigitalReceipt(
                receiptNo, studentId, s.getFullName(), bookId, b.getTitle(),
                b.getAuthor(), borrowDateTime, dueDate,
                borrowingPolicy.initialDays() + " days", "ACTIVE", "");
        receipts.put(receiptNo, receipt);

        refreshInventoryAndQueue();
        persist();

        res.put("success", true);
        res.put("recordId", recordId);
        res.put("receiptNo", receiptNo);
        res.put("dueDate", dueDate);
        res.put("borrowDate", borrowDate);
        res.put("message", "Book borrowed successfully. A digital receipt has been generated.");
        return res;
    }

    /** Borrows a book and includes the generated receipt fields on success. */
    public synchronized Map<String, Object> borrowBookWithReceipt(String studentId, String bookId) {
        Map<String, Object> result = borrowBook(studentId, bookId);
        if (Boolean.TRUE.equals(result.get("success"))) {
            result.putAll(receiptToView(receipts.get(result.get("receiptNo"))));
        }
        return result;
    }

    public synchronized Map<String, Object> returnBook(String studentId, String recordId,
                                                       String ignoredDamageCategory) {
        return requestReturn(studentId, recordId);
    }

    public synchronized Map<String, Object> requestReturn(String studentId, String recordId) {
        checkAndExpireReservations();
        Map<String, Object> res = new LinkedHashMap<>();
        BorrowingRecord rec = borrowings.get(recordId);
        if (rec == null) return error(res, "Borrowing record not found.");
        if (!rec.getStudentId().equals(studentId)) {
            return error(res, "This borrowing record does not belong to your account.");
        }
        if (rec.getStatus() == BorrowingRecord.Status.RETURNED) {
            return error(res, "This book has already been returned.");
        }
        if (rec.getStatus() == BorrowingRecord.Status.LOST) {
            return error(res, "This borrowing has been confirmed lost and cannot be returned through this action.");
        }
        if (rec.getStatus() == BorrowingRecord.Status.PENDING_RETURN)
            return error(res, "A return request is already pending librarian inspection.");
        if (rec.getStatus() != BorrowingRecord.Status.ACTIVE)
            return error(res, "Only active borrowings can be returned.");

        rec.setReturnRequestDate(todayIso());
        rec.setStatus(BorrowingRecord.Status.PENDING_RETURN);
        DigitalReceipt d = receipts.get(rec.getReceiptNo());
        if (d != null) d.setStatus("PENDING_RETURN");

        // Keep the copy allocated until a librarian confirms physical receipt.
        persist();
        res.put("success", true);
        res.put("recordId", recordId);
        res.put("returnRequestDate", rec.getReturnRequestDate());
        res.put("status", rec.getStatus().name());
        res.put("message", "Return request submitted. The book will remain borrowed until the librarian inspects and confirms it.");
        return res;
    }

    public synchronized Map<String, Object> confirmReturn(String recordId, String damageCategory,
                                                          String otherPenaltyText, String reason,
                                                          String staffName) {
        Map<String, Object> res = new LinkedHashMap<>();
        BorrowingRecord rec = borrowings.get(recordId);
        if (rec == null) return error(res, "Borrowing record not found.");
        if (rec.getStatus() != BorrowingRecord.Status.PENDING_RETURN)
            return error(res, "This borrowing has no pending return request.");
        String category = damageCategory == null ? "none" : damageCategory.trim().toLowerCase(Locale.ROOT);
        int damage;
        try { damage = penaltyPolicy.damageCharge(category); }
        catch (IllegalArgumentException ex) { return error(res, ex.getMessage()); }
        int other = 0;
        if (otherPenaltyText != null && !otherPenaltyText.isBlank()) {
            try { other = Integer.parseInt(otherPenaltyText.trim()); }
            catch (NumberFormatException ex) { return error(res, "Other penalty amount must be a whole number of pesos."); }
            if (other < 0) return error(res, "Other penalty amount cannot be negative.");
        }
        if (other > 0 && (reason == null || reason.isBlank()))
            return error(res, "Enter a reason for the additional penalty.");
        int overdueDays = penaltyPolicy.overdueDays(rec, LocalDate.now());
        int overdue = penaltyPolicy.overdueCharge(overdueDays);
        rec.setDamageCategory(category);
        rec.setDamagePenalty(damage);
        rec.setOverduePenalty(overdue);
        rec.setOtherPenalty(other);
        rec.setOtherPaid(other == 0);
        rec.setDamagePaid(damage == 0);
        rec.setOverduePaid(overdue == 0);
        String penaltyReason = reason == null ? "" : reason.trim();
        if (penaltyReason.isEmpty() && overdue + damage > 0) {
            List<String> reasons = new ArrayList<>();
            if (overdue > 0) reasons.add("late return");
            if (damage > 0) reasons.add(category + " damage");
            penaltyReason = String.join("; ", reasons);
        }
        rec.setPenaltyReason(penaltyReason);
        rec.setReturnDate(todayIso());
        boolean hasPenalty = overdue + damage + other > 0;
        rec.setPenaltyAssessedDate(hasPenalty ? todayIso() : "");
        rec.setDailyFeePaidThrough("");
        rec.setStatus(BorrowingRecord.Status.RETURNED);
        rec.recordSettlement("return confirmed; condition " + category, staffName, todayIso());
        DigitalReceipt receipt = receipts.get(rec.getReceiptNo());
        if (receipt != null) {
            receipt.setStatus(hasPenalty ? "RETURNED-OVERDUE" : "RETURNED");
            receipt.setReturnDate(rec.getReturnDate());
        }
        refreshInventoryAndQueue();
        persist();
        res.put("success", true);
        res.put("message", hasPenalty ? "Return confirmed. Penalties have been recorded for librarian settlement." : "Return confirmed. No penalty incurred.");
        res.put("totalPenalty", overdue + damage + other);
        return res;
    }

    public synchronized Map<String, Object> extendBorrowing(String studentId, String recordId) {
        checkAndExpireReservations();
        Map<String, Object> res = new LinkedHashMap<>();
        BorrowingRecord rec = borrowings.get(recordId);
        if (rec == null) return error(res, "Borrowing record not found.");
        if (!rec.getStudentId().equals(studentId)) {
            return error(res, "This borrowing record does not belong to your account.");
        }
        String reason = borrowingPolicy.extensionRejection(rec, penaltyPolicy, LocalDate.now());
        if (reason != null) return error(res, reason);
        // Extend the current due date.
        LocalDate newDue = borrowingPolicy.extendedDueDate(rec);
        rec.setDueDate(newDue.format(DateTimeFormatter.ISO_DATE));
        rec.setExtended(true);

        DigitalReceipt d = receipts.get(rec.getReceiptNo());
        if (d != null) {
            d.setDueDate(rec.getDueDate());
            long duration = ChronoUnit.DAYS.between(LocalDate.parse(rec.getBorrowDate()), newDue);
            d.setDuration(duration + " days (extended)");
        }
        refreshInventoryAndQueue();
        persist();

        res.put("success", true);
        res.put("recordId", recordId);
        res.put("newDueDate", rec.getDueDate());
        res.put("extended", true);
        res.put("message", "Borrowing extended by " + borrowingPolicy.extensionDays()
                + " days. New due date: " + rec.getDueDate());
        return res;
    }

    // =====================================================================
    //  Reservations
    // =====================================================================
    // Keep the existing response format for web clients.
    public Map<String, Object> createReservation(String studentId, String bookId) {
        try {
            return reserveOrThrow(studentId, bookId);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return error(new LinkedHashMap<>(), ex.getMessage());
        }
    }

    /**
     * Requests a hold or a place on the waitlist.
     * @throws IllegalArgumentException if the student or book is unknown
     * @throws IllegalStateException if the request violates a reservation rule
     */
    public synchronized Map<String, Object> reserveOrThrow(String studentId, String bookId) {
        Map<String, Object> res = new LinkedHashMap<>();
        Student s = students.get(studentId);
        if (s == null) throw new IllegalArgumentException("Student not found.");
        Book b = books.get(bookId);
        if (b == null) throw new IllegalArgumentException("Book not found.");

        // Refresh reservation expiries first.
        checkAndExpireReservations();

        // Block users with unreturned overdue books or unpaid penalties.
        String blockReason = borrowingBlockedReason(studentId);
        if (blockReason != null) throw new IllegalStateException(blockReason);

        if (b.getTotalCopies() == 0) {
            throw new IllegalStateException("This book has no remaining copies.");
        }

        // Report a pending duplicate even when the student has reached the limit.
        for (Reservation r : reservations.values()) {
            if (r.getStudentId().equals(studentId)
                    && r.getBookId().equals(bookId)
                    && r.isPending()) {
                throw new IllegalStateException("You have already reserved this book.");
            }
        }

        if (countPendingReservations(studentId) >= reservationPolicy.maxActiveReservations()) {
            throw new IllegalStateException("You have reached the reservation limit of "
                    + reservationPolicy.maxActiveReservations() + " pending requests. "
                    + "Please cancel a request or pick up a held book first.");
        }

        String reservationId = nextReservationId();
        Reservation r = new Reservation();
        r.setReservationId(reservationId);
        r.setStudentId(studentId);
        r.setBookId(bookId);
        r.setReserveDate(todayIso());
        r.setStatus(Reservation.Status.WAITING);
        r.setExpiredPenalty(0);
        r.setPaidExpired(false);
        reservations.put(reservationId, r);

        refreshInventoryAndQueue();
        persist();

        res.put("success", true);
        res.put("reservationId", reservationId);
        res.put("bookId", bookId);
        res.put("reserveDate", r.getReserveDate());
        res.put("status", r.getStatus().name());
        res.put("expiryDate", r.getExpiryDate() == null ? "" : r.getExpiryDate());
        if (r.isActive()) {
            res.put("message", "Book reserved successfully. Pickup ends on " + r.getExpiryDate() + ".");
        } else {
            int position = queuePosition(r);
            res.put("queuePosition", position);
            res.put("message", "You joined the waitlist at position " + position + ".");
        }
        return res;
    }

    public synchronized Map<String, Object> cancelReservation(String studentId, String reservationId) {
        checkAndExpireReservations();
        Map<String, Object> res = new LinkedHashMap<>();
        Reservation r = reservations.get(reservationId);
        if (r == null) return error(res, "Reservation not found.");
        if (!r.getStudentId().equals(studentId)) {
            return error(res, "This reservation does not belong to your account.");
        }
        if (r.getStatus() == Reservation.Status.CANCELED) {
            return error(res, "This reservation has already been canceled.");
        }
        if (r.getStatus() == Reservation.Status.COMPLETED) {
            return error(res, "This reservation has already been converted into a borrowing "
                    + "and cannot be canceled.");
        }
        if (r.getStatus() == Reservation.Status.EXPIRED) {
            return error(res, "This reservation has expired and cannot be canceled. "
                    + "Please settle the expiry penalty to regain borrowing privileges.");
        }

        r.setStatus(Reservation.Status.CANCELED);

        Book b = books.get(r.getBookId());
        refreshInventoryAndQueue();
        persist();

        res.put("success", true);
        res.put("reservationId", reservationId);
        res.put("newBookStatus", b == null ? "UNKNOWN" : b.getStatus().name());
        res.put("message", "Reservation canceled.");
        return res;
    }

    /**
     * Convert one of the student's ACTIVE reservations into a borrowing
     * transaction.  The reservation is marked COMPLETED (it is preserved
     * in history - not deleted), the book becomes BORROWED, and a digital
     * receipt is generated exactly as in a normal borrowing.
     *
     * The same borrowing eligibility and limit apply to the conversion.
     */
    public synchronized Map<String, Object> borrowReservedBook(String studentId,
                                                              String reservationId) {
        checkAndExpireReservations();
        Map<String, Object> res = new LinkedHashMap<>();
        Student s = students.get(studentId);
        if (s == null) return error(res, "Student not found.");
        Reservation r = reservations.get(reservationId);
        if (r == null) return error(res, "Reservation not found.");
        if (!r.getStudentId().equals(studentId)) {
            return error(res, "This reservation does not belong to your account.");
        }
        if (r.getStatus() != Reservation.Status.ACTIVE) {
            return error(res, "Only ACTIVE reservations can be converted into a borrowing. "
                    + "This reservation is " + r.getStatus().name() + ".");
        }

        // Block users with unreturned overdue books or unpaid penalties.
        String blockReason = borrowingBlockedReason(studentId);
        if (blockReason != null) return error(res, blockReason);

        // Max 2 active borrowings per student (reservations don't count
        // until they are converted into a borrowing).
        if (countActiveBorrowings(studentId) >= borrowingPolicy.maxActiveBorrowings()) {
            return error(res, "You have reached the borrowing limit of "
                    + borrowingPolicy.maxActiveBorrowings() + " active books. Please return one before "
                    + "converting another reservation into a borrowing.");
        }

        Book b = books.get(r.getBookId());
        if (b == null) return error(res, "Book no longer exists.");

        // Create the borrowing + receipt (same flow as borrowBook).
        String recordId = nextBorrowId();
        String receiptNo = nextReceiptNo();
        String borrowDate = todayIso();
        String dueDate = todayPlusDays(borrowingPolicy.initialDays());
        String borrowDateTime = nowIso();

        BorrowingRecord rec = new BorrowingRecord();
        rec.setRecordId(recordId);
        rec.setStudentId(studentId);
        rec.setBookId(r.getBookId());
        rec.setBorrowDate(borrowDate);
        rec.setDueDate(dueDate);
        rec.setOriginalDueDate(dueDate);
        rec.setExtended(false);
        rec.setReturnDate("");
        rec.setStatus(BorrowingRecord.Status.ACTIVE);
        rec.setDamageCategory("none");
        rec.setDamagePenalty(0);
        rec.setOverduePenalty(0);
        rec.setReceiptNo(receiptNo);
        rec.setLost(false);
        rec.setLostPenalty(0);
        rec.setLostDate("");
        rec.setPaidLost(false);
        borrowings.put(recordId, rec);

        DigitalReceipt receipt = new DigitalReceipt(
                receiptNo, studentId, s.getFullName(), r.getBookId(), b.getTitle(),
                b.getAuthor(), borrowDateTime, dueDate,
                borrowingPolicy.initialDays() + " days", "ACTIVE", "");
        receipts.put(receiptNo, receipt);

        // Mark the reservation as COMPLETED (it stays in history).
        r.setStatus(Reservation.Status.COMPLETED);
        refreshInventoryAndQueue();
        persist();

        res.put("success", true);
        res.put("recordId", recordId);
        res.put("receiptNo", receiptNo);
        res.put("dueDate", dueDate);
        res.put("borrowDate", borrowDate);
        res.put("reservationId", reservationId);
        res.put("message", "Reservation converted to borrowing. A digital receipt has been generated.");
        return res;
    }

    // =====================================================================
    //  Profile / history queries
    // =====================================================================
    public synchronized Map<String, Object> getProfile(String studentId) {
        checkAndExpireReservations();
        Map<String, Object> res = new LinkedHashMap<>();
        Student s = students.get(studentId);
        if (s == null) {
            res.put("success", false);
            res.put("message", "Student not found.");
            return res;
        }
        res.put("success", true);
        res.put("studentId", s.getStudentId());
        res.put("fullName", s.getFullName());
        res.put("phone", s.getPhone());
        res.put("registeredAt", s.getRegisteredAt());
        res.put("activeBorrowings", countActiveBorrowings(studentId));
        long activeReservations = reservations.values().stream()
                .filter(r -> r.getStudentId().equals(studentId) && r.isActive()).count();
        res.put("activeReservations", activeReservations);
        res.put("pendingReservations", countPendingReservations(studentId));
        res.put("maxBorrowings", borrowingPolicy.maxActiveBorrowings());
        res.put("maxReservations", reservationPolicy.maxActiveReservations());
        // Expose any blocking reason so the UI can warn the student.
        String block = borrowingBlockedReason(studentId);
        res.put("blocked", block != null);
        res.put("blockReason", block == null ? "" : block);
        return res;
    }

    public synchronized List<Map<String, Object>> getBorrowedBooks(String studentId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (BorrowingRecord r : borrowings.values()) {
            if (!r.getStudentId().equals(studentId)) continue;
            if (r.getStatus() != BorrowingRecord.Status.ACTIVE
                    && r.getStatus() != BorrowingRecord.Status.PENDING_RETURN) continue;
            out.add(recordToView(r));
        }
        return out;
    }

    public synchronized List<Map<String, Object>> getReservations(String studentId) {
        checkAndExpireReservations();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Reservation r : reservations.values()) {
            if (!r.getStudentId().equals(studentId)) continue;
            out.add(reservationToView(r));
        }
        return out;
    }

    /** Returns library-wide operational data for the authenticated staff view. */
    public synchronized Map<String, Object> getStaffOverview() {
        checkAndExpireReservations();
        List<Map<String, Object>> loanViews = new ArrayList<>();
        int overdueCount = 0;
        for (BorrowingRecord record : borrowings.values()) {
            Map<String, Object> view = recordToView(record);
            loanViews.add(view);
            if (((Number) view.get("overdueDays")).intValue() > 0) overdueCount++;
        }

        List<Map<String, Object>> reservationViews = new ArrayList<>();
        int waitingCount = 0;
        int activeReservationCount = 0;
        for (Reservation reservation : reservations.values()) {
            Map<String, Object> view = reservationToView(reservation);
            reservationViews.add(view);
            if (reservation.getStatus() == Reservation.Status.WAITING) waitingCount++;
            if (reservation.getStatus() == Reservation.Status.ACTIVE) activeReservationCount++;
        }

        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("success", true);
        overview.put("books", listBooks(null, null));
        overview.put("borrowings", loanViews);
        overview.put("pendingReturns", loanViews.stream()
                .filter(v -> BorrowingRecord.Status.PENDING_RETURN.name().equals(v.get("status"))).collect(Collectors.toUnmodifiableList()));
        overview.put("reservations", reservationViews);
        overview.put("penalties", getStaffPenalties());
        overview.put("metrics", Map.of(
                "bookTitles", books.size(),
                "activeBorrowings", countStatus(BorrowingRecord.Status.ACTIVE),
                "overdueBorrowings", overdueCount,
                "activeReservations", activeReservationCount,
                "waitingReservations", waitingCount));
        overview.put("pendingLostConfirmations", loanViews.stream().filter(v -> "ACTIVE".equals(v.get("status")) && ((Number)v.get("overdueDays")).intValue() >= 3).collect(Collectors.toUnmodifiableList()));
        return overview;
    }

    private List<Map<String, Object>> getStaffPenalties() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (BorrowingRecord record : borrowings.values()) {
            if (record.getStatus() == BorrowingRecord.Status.RETURNED
                    || record.getStatus() == BorrowingRecord.Status.LOST)
                addStaffPenalty(out, "overdue", record.getRecordId(), record.getStudentId(), record.getBookId(), record.getOverduePenalty(),
                        record.getOverduePenalty() <= 0 || record.isOverduePaid(), record.getSettlementHistory());
            addStaffPenalty(out, "damage", record.getRecordId(), record.getStudentId(), record.getBookId(), record.getDamagePenalty(),
                    record.getDamagePenalty() <= 0 || record.isDamagePaid(), record.getSettlementHistory());
            addStaffPenalty(out, "lost", record.getRecordId(), record.getStudentId(), record.getBookId(), record.getLostPenalty(),
                    !record.isLost() || record.isPaidLost(), record.getSettlementHistory());
            addStaffPenalty(out, "other", record.getRecordId(), record.getStudentId(), record.getBookId(), record.getOtherPenalty(),
                    record.getOtherPenalty() <= 0 || record.isOtherPaid(), record.getSettlementHistory());
            addStaffPenalty(out, "daily", record.getRecordId(), record.getStudentId(), record.getBookId(),
                    record.currentDailyUnpaidFee(LocalDate.now()), false, record.getSettlementHistory());
        }
        for (Reservation reservation : reservations.values()) {
            if (reservation.getStatus() != Reservation.Status.EXPIRED) continue;
            addStaffPenalty(out, "expired", reservation.getReservationId(), reservation.getStudentId(), reservation.getBookId(),
                    reservation.getExpiredPenalty(), reservation.isPaidExpired(), reservation.getSettlementHistory());
        }
        return out;
    }

    private void addStaffPenalty(List<Map<String, Object>> out, String type, String id, String studentId,
                                 String bookId, int amount, boolean settled, String history) {
        if (amount <= 0) return;
        Book book = books.get(bookId);
        Map<String, Object> item = new LinkedHashMap<>();
        String reason = type;
        BorrowingRecord borrowing = borrowings.get(id);
        if ("overdue".equals(type)) reason = "Late return after " + (borrowing == null ? "the due date" : borrowing.getDueDate());
        else if ("damage".equals(type) && borrowing != null) reason = "Book condition: " + borrowing.getDamageCategory();
        else if ("other".equals(type) && borrowing != null && !borrowing.getPenaltyReason().isBlank()) reason = borrowing.getPenaltyReason();
        else if ("daily".equals(type)) reason = "Unpaid penalty increases by PHP 5 per day";
        else if ("lost".equals(type)) reason = "Book confirmed lost";
        else if ("expired".equals(type)) reason = "Expired reservation";
        item.put("type", type); item.put("relatedId", id); item.put("studentId", studentId);
        item.put("bookTitle", book == null ? bookId : book.getTitle()); item.put("amount", amount);
        item.put("reason", reason);
        item.put("settled", settled); item.put("settlementHistory", history == null ? "" : history);
        out.add(item);
    }

    private long countStatus(BorrowingRecord.Status status) {
        return borrowings.values().stream().filter(record -> record.getStatus() == status
                || (status == BorrowingRecord.Status.ACTIVE
                    && record.getStatus() == BorrowingRecord.Status.PENDING_RETURN)).count();
    }

    public synchronized List<Map<String, Object>> getTransactionHistory(String studentId) {
        checkAndExpireReservations();
        List<Map<String, Object>> out = new ArrayList<>();
        for (BorrowingRecord r : borrowings.values()) {
            if (!r.getStudentId().equals(studentId)) continue;
            out.add(recordToView(r));
        }
        for (Reservation r : reservations.values()) {
            if (!r.getStudentId().equals(studentId)) continue;
            out.add(reservationToView(r));
        }
        return out;
    }

    public synchronized List<Map<String, Object>> getReceipts(String studentId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (DigitalReceipt d : receipts.values()) {
            if (!d.getStudentId().equals(studentId)) continue;
            out.add(receiptToView(d));
        }
        return out;
    }

    public synchronized Map<String, Object> getReceipt(String studentId, String receiptNo) {
        Map<String, Object> res = new LinkedHashMap<>();
        DigitalReceipt d = receipts.get(receiptNo);
        if (d == null) return error(res, "Receipt not found.");
        if (!d.getStudentId().equals(studentId)) {
            return error(res, "This receipt does not belong to your account.");
        }
        res.put("success", true);
        res.put("receipt", receiptToView(d));
        return res;
    }

    public synchronized List<Map<String, Object>> getPenalties(String studentId) {
        // Refresh reservation expiries so the penalty list is up to date.
        checkAndExpireReservations();
        List<Map<String, Object>> out = new ArrayList<>();
        LocalDate today = LocalDate.now();
        for (BorrowingRecord r : borrowings.values()) {
            if (!r.getStudentId().equals(studentId)) continue;
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("type", "borrowing");
            p.put("recordId", r.getRecordId());
            Book b = books.get(r.getBookId());
            p.put("bookTitle", b == null ? r.getBookId() : b.getTitle());
            p.put("dueDate", r.getDueDate());
            p.put("returnDate", r.getReturnDate());
            p.put("status", r.getStatus().name());

            int overdueDays;
            int overduePenalty;
            if (r.getStatus() == BorrowingRecord.Status.RETURNED
                    || r.getStatus() == BorrowingRecord.Status.LOST) {
                overdueDays = penaltyPolicy.overdueDays(r, LocalDate.now());
                overduePenalty = r.getOverduePenalty();
            } else {
                overdueDays = penaltyPolicy.overdueDays(r, today);
                overduePenalty = penaltyPolicy.overdueCharge(overdueDays);
            }
            p.put("overdueDays", overdueDays);
            p.put("overduePenalty", overduePenalty);
            p.put("damageCategory", r.getDamageCategory());
            p.put("damagePenalty", r.getDamagePenalty());

            // Lost-book penalty (separate line item)
            p.put("lost", r.isLost());
            p.put("lostPenalty", r.getLostPenalty());
            p.put("lostDate", r.getLostDate() == null ? "" : r.getLostDate());
            p.put("lostPaid", r.isPaidLost());
            p.put("otherPenalty", r.getOtherPenalty());
            p.put("otherPaid", r.isOtherPaid());
            p.put("otherReason", r.getPenaltyReason());
            p.put("dailyUnpaidFee", r.currentDailyUnpaidFee(today));

            int total = overduePenalty + r.getDamagePenalty() + (r.isLost() ? r.getLostPenalty() : 0)
                    + r.getOtherPenalty() + r.currentDailyUnpaidFee(today);
            p.put("totalPenalty", total);
            // Each charge remains outstanding until the librarian records its settlement.
            boolean overdueSettled = overduePenalty <= 0 || r.isOverduePaid();
            boolean damageSettled = r.getDamagePenalty() <= 0 || r.isDamagePaid();
            boolean lostSettled = !r.isLost() || r.isPaidLost();
            boolean otherSettled = r.getOtherPenalty() <= 0 || r.isOtherPaid();
            p.put("overdueSettled", overdueSettled);
            p.put("damageSettled", damageSettled);
            p.put("lostSettled", lostSettled);
            p.put("otherSettled", otherSettled);
            p.put("settlementHistory", r.getSettlementHistory());
            p.put("paid", overdueSettled && damageSettled && lostSettled && otherSettled
                    && r.currentDailyUnpaidFee(today) == 0);
            p.put("settlementStatus", total == 0 ? "No Penalty"
                    : (Boolean.TRUE.equals(p.get("paid")) ? "Paid" : "Unpaid"));
            p.put("canPay", false);
            out.add(p);
        }
        // Expired reservations appear as their own penalty entries.
        for (Reservation r : reservations.values()) {
            if (!r.getStudentId().equals(studentId)) continue;
            if (r.getStatus() != Reservation.Status.EXPIRED) continue;
            Map<String, Object> p = new LinkedHashMap<>();
            Book b = books.get(r.getBookId());
            p.put("type", "expired-reservation");
            p.put("reservationId", r.getReservationId());
            p.put("bookTitle", b == null ? r.getBookId() : b.getTitle());
            p.put("reserveDate", r.getReserveDate());
            p.put("expiryDate", r.getExpiryDate() == null ? "" : r.getExpiryDate());
            p.put("status", r.getStatus().name());
            p.put("expiredPenalty", r.getExpiredPenalty());
            p.put("totalPenalty", r.getExpiredPenalty());
            p.put("paid", r.isPaidExpired());
            p.put("settlementStatus", r.isPaidExpired() ? "Paid" : "Unpaid");
            p.put("penaltyReason", "Expired reservation");
            p.put("canPay", false);
            p.put("settlementHistory", r.getSettlementHistory());
            out.add(p);
        }
        return out;
    }

    // =====================================================================
    //  View mappers
    // =====================================================================
    private Map<String, Object> recordToView(BorrowingRecord r) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("recordId", r.getRecordId());
        v.put("studentId", r.getStudentId());
        v.put("bookId", r.getBookId());
        Book b = books.get(r.getBookId());
        v.put("bookTitle", b == null ? r.getBookId() : b.getTitle());
        v.put("bookAuthor", b == null ? "" : b.getAuthor());
        v.put("borrowDate", r.getBorrowDate());
        v.put("dueDate", r.getDueDate());
        v.put("originalDueDate", r.getOriginalDueDate());
        v.put("extendedDueDate", r.isExtended() ? r.getDueDate() : "");
        v.put("extended", r.isExtended());
        String rejection = borrowingPolicy.extensionRejection(r, penaltyPolicy, LocalDate.now());
        v.put("extensionRejection", rejection);
        if (rejection == null) v.put("extensionPreview", borrowingPolicy.extendedDueDate(r).toString());
        v.put("returnDate", r.getReturnDate());
        v.put("returnRequestDate", r.getReturnRequestDate());
        v.put("status", r.getStatus().name());
        v.put("damageCategory", r.getDamageCategory());
        v.put("penaltyReason", r.getPenaltyReason());
        v.put("otherPenalty", r.getOtherPenalty());
        v.put("otherPaid", r.isOtherPaid());
        v.put("dailyUnpaidFee", r.currentDailyUnpaidFee(LocalDate.now()));
        v.put("penaltyAssessedDate", r.getPenaltyAssessedDate());
        List<String> penaltyTypes = new ArrayList<>();
        int displayedOverdue = r.getStatus() == BorrowingRecord.Status.ACTIVE
                || r.getStatus() == BorrowingRecord.Status.PENDING_RETURN
                ? penaltyPolicy.overdueCharge(penaltyPolicy.overdueDays(r, LocalDate.now())) : r.getOverduePenalty();
        if (displayedOverdue > 0) penaltyTypes.add("Overdue");
        if (r.getDamagePenalty() > 0) penaltyTypes.add("Damaged");
        if (r.isLost() && r.getLostPenalty() > 0) penaltyTypes.add("Lost book");
        if (r.getOtherPenalty() > 0) penaltyTypes.add("Other");
        if (r.currentDailyUnpaidFee(LocalDate.now()) > 0) penaltyTypes.add("Daily unpaid fee");
        v.put("penaltyType", penaltyTypes.isEmpty() ? "None" : String.join(", ", penaltyTypes));
        boolean allPenaltiesPaid = (!displayedOverdueIsAssessed(r) || r.isOverduePaid())
                && (r.getDamagePenalty() <= 0 || r.isDamagePaid())
                && (!r.isLost() || r.isPaidLost())
                && (r.getOtherPenalty() <= 0 || r.isOtherPaid())
                && r.currentDailyUnpaidFee(LocalDate.now()) == 0;
        int assessedTotal = r.getOverduePenalty() + r.getDamagePenalty() + r.getLostPenalty()
                + r.getOtherPenalty() + r.currentDailyUnpaidFee(LocalDate.now());
        String paymentStatus = r.getStatus() == BorrowingRecord.Status.PENDING_RETURN ? "Pending Inspection"
                : assessedTotal == 0 ? "No Penalty" : allPenaltiesPaid ? "Paid" : "Unpaid";
        v.put("paymentStatus", paymentStatus);
        v.put("damagePenalty", r.getDamagePenalty());
        v.put("receiptNo", r.getReceiptNo());
        v.put("lost", r.isLost());
        v.put("lostPenalty", r.getLostPenalty());
        v.put("lostDate", r.getLostDate() == null ? "" : r.getLostDate());
        v.put("lostPaid", r.isPaidLost());
        v.put("overduePaid", r.isOverduePaid());
        v.put("damagePaid", r.isDamagePaid());
        v.put("settlementHistory", r.getSettlementHistory());

        // Live overdue flag for active records
        if (r.getStatus() == BorrowingRecord.Status.ACTIVE
                || r.getStatus() == BorrowingRecord.Status.PENDING_RETURN) {
            int od = penaltyPolicy.overdueDays(r, LocalDate.now());
            v.put("overdueDays", od);
            v.put("overduePenalty", penaltyPolicy.overdueCharge(od));
            v.put("computedStatus", r.getStatus() == BorrowingRecord.Status.PENDING_RETURN
                    ? "PENDING_RETURN" : (od > 0 ? "OVERDUE" : "ACTIVE"));
        } else {
            v.put("overdueDays", penaltyPolicy.overdueDays(r, LocalDate.now()));
            v.put("overduePenalty", r.getOverduePenalty());
            v.put("computedStatus", r.getStatus().name());
        }
        return v;
    }

    private boolean displayedOverdueIsAssessed(BorrowingRecord record) {
        return record.getStatus() == BorrowingRecord.Status.RETURNED
                || record.getStatus() == BorrowingRecord.Status.LOST;
    }

    private Map<String, Object> reservationToView(Reservation r) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("reservationId", r.getReservationId());
        v.put("studentId", r.getStudentId());
        v.put("bookId", r.getBookId());
        Book b = books.get(r.getBookId());
        v.put("bookTitle", b == null ? r.getBookId() : b.getTitle());
        v.put("bookAuthor", b == null ? "" : b.getAuthor());
        v.put("reserveDate", r.getReserveDate());
        v.put("expiryDate", r.getExpiryDate() == null ? "" : r.getExpiryDate());
        v.put("status", r.getStatus().name());
        if (r.getStatus() == Reservation.Status.WAITING) v.put("queuePosition", queuePosition(r));
        v.put("expiredPenalty", r.getExpiredPenalty());
        v.put("expiredPaid", r.isPaidExpired());
        v.put("settlementHistory", r.getSettlementHistory());
        return v;
    }

    private Map<String, Object> receiptToView(DigitalReceipt d) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("receiptNo", d.getReceiptNo());
        v.put("studentId", d.getStudentId());
        v.put("studentName", d.getStudentName());
        v.put("bookId", d.getBookId());
        v.put("bookTitle", d.getBookTitle());
        v.put("author", d.getAuthor());
        v.put("borrowDateTime", d.getBorrowDateTime());
        v.put("dueDate", d.getDueDate());
        v.put("duration", d.getDuration());
        v.put("status", d.getStatus());
        v.put("returnDate", d.getReturnDate());
        return v;
    }

    // =====================================================================
    //  Helpers
    // =====================================================================

    /**
     * Auto-expire any ACTIVE reservation whose pickup window has elapsed.
     * Expired holds release their copies for the queue and charge their
     * owners a penalty that blocks borrowing and reservations until paid.
     */
    public synchronized void checkAndExpireReservations() {
        LocalDate today = LocalDate.now();
        boolean changed = false;
        for (Reservation r : reservations.values()) {
            if (r.getStatus() != Reservation.Status.ACTIVE) continue;
            LocalDate expiry = parseDate(r.getExpiryDate());
            if (expiry == null) {
                // Backfill expiry date for old records.
                LocalDate created = parseDate(r.getReserveDate());
                if (created == null) created = today;
                expiry = reservationPolicy.expiryDate(created);
                r.setExpiryDate(expiry.format(DateTimeFormatter.ISO_DATE));
                changed = true;
            }
            if (reservationPolicy.hasExpired(expiry, today)) {
                r.setStatus(Reservation.Status.EXPIRED);
                r.setExpiredPenalty(penaltyPolicy.expiredReservationCharge());
                r.setPaidExpired(false);
                changed = true;
            }
        }
        if (refreshInventoryAndQueue() || changed) persist();
    }

    /**
     * Returns a non-null reason if the student cannot borrow or reserve,
     * otherwise null. The policy checks overdue active borrowings and
     * outstanding overdue, damage, lost-book, other, daily-fee, and
     * expired-reservation penalties.
     */
    public synchronized String borrowingBlockedReason(String studentId) {
        return borrowingPolicy.blockedReason(studentId, borrowings.values(), reservations.values(),
                bookId -> {
                    Book book = books.get(bookId);
                    return book == null ? bookId : book.getTitle();
                }, penaltyPolicy, LocalDate.now());
    }

    /**
     * Rejects student requests to mark a borrowing as lost. Only a staff
     * member can confirm a lost book through {@link #confirmLost}, which
     * closes the borrowing, adjusts inventory, and records penalties.
     */
    public synchronized Map<String, Object> markBookAsLost(String studentId, String recordId) {
        checkAndExpireReservations();
        Map<String, Object> res = new LinkedHashMap<>();
        BorrowingRecord rec = borrowings.get(recordId);
        if (rec == null) return error(res, "Borrowing record not found.");
        if (!rec.getStudentId().equals(studentId)) {
            return error(res, "This borrowing record does not belong to your account.");
        }
        if (rec.getStatus() == BorrowingRecord.Status.RETURNED) {
            return error(res, "This book has already been returned.");
        }
        if (rec.getStatus() == BorrowingRecord.Status.LOST) {
            return error(res, "This borrowing has been confirmed lost and cannot be returned through this action.");
        }
        if (rec.isLost()) {
            return error(res, "This book has already been reported as lost.");
        }
        return error(res, "Students cannot report books as lost. The system flags overdue books for librarian review.");
    }

    public synchronized Map<String, Object> confirmLost(String recordId, String staffName) {
        Map<String, Object> res = new LinkedHashMap<>();
        BorrowingRecord rec = borrowings.get(recordId);
        if (rec == null) return error(res, "Borrowing record not found.");
        if (rec.getStatus() != BorrowingRecord.Status.ACTIVE) return error(res, "This borrowing is no longer active.");
        int days = penaltyPolicy.overdueDays(rec, LocalDate.now());
        if (days < 3) return error(res, "A book can be confirmed lost after it is at least 3 days overdue.");
        int lostPenalty = penaltyPolicy.lostBookCharge();
        rec.setOverduePenalty(penaltyPolicy.overdueCharge(days));
        rec.setOverduePaid(false);
        rec.setLost(true); rec.setLostPenalty(lostPenalty); rec.setLostDate(todayIso());
        rec.setPenaltyAssessedDate(todayIso());
        rec.setReturnDate(""); rec.setStatus(BorrowingRecord.Status.LOST);
        rec.recordSettlement("lost-book status confirmed", staffName, todayIso());
        Book b = books.get(rec.getBookId());
        if (b != null) {
            b.setAvailableCopies(Math.min(b.getAvailableCopies(), Math.max(0, b.getTotalCopies() - 1)));
            b.setTotalCopies(Math.max(0, b.getTotalCopies() - 1));
        }
        DigitalReceipt d = receipts.get(rec.getReceiptNo());
        if (d != null) { d.setStatus("LOST"); d.setReturnDate(""); }
        refreshInventoryAndQueue(); persist();
        res.put("success", true); res.put("message", "Lost book confirmed and penalty applied.");
        return res;
    }

    public synchronized Map<String, Object> confirmPenaltySettlement(String type, String relatedId, String staffName) {
        Map<String, Object> res = new LinkedHashMap<>();
        String kind = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
        String date = todayIso();
        if ("expired".equals(kind)) {
            Reservation reservation = reservations.get(relatedId);
            if (reservation == null || reservation.getStatus() != Reservation.Status.EXPIRED)
                return error(res, "Expired reservation penalty not found.");
            if (reservation.isPaidExpired()) return error(res, "This penalty is already settled.");
            reservation.setPaidExpired(true);
            reservation.recordSettlement(staffName, date);
        } else {
            BorrowingRecord rec = borrowings.get(relatedId);
            if (rec == null) return error(res, "Borrowing record not found.");
            switch (kind) {
                case "overdue":
                    if (rec.getStatus() == BorrowingRecord.Status.ACTIVE
                            || rec.getStatus() == BorrowingRecord.Status.PENDING_RETURN)
                        return error(res, "The book must be returned or confirmed lost before settling its final overdue penalty.");
                    if (rec.isOverduePaid()) return error(res, "This penalty is already settled.");
                    if (rec.getOverduePenalty() <= 0) return error(res, "This record has no overdue penalty.");
                    rec.freezeDailyFee(LocalDate.now()); rec.setOverduePaid(true);
                    break;
                case "damage":
                    if (rec.isDamagePaid()) return error(res, "This penalty is already settled.");
                    if (rec.getDamagePenalty() <= 0) return error(res, "This record has no damage penalty.");
                    rec.freezeDailyFee(LocalDate.now()); rec.setDamagePaid(true);
                    break;
                case "other":
                    if (rec.isOtherPaid()) return error(res, "This penalty is already settled.");
                    if (rec.getOtherPenalty() <= 0) return error(res, "This record has no other penalty.");
                    rec.freezeDailyFee(LocalDate.now()); rec.setOtherPaid(true);
                    break;
                case "daily":
                    if (rec.currentDailyUnpaidFee(LocalDate.now()) <= 0)
                        return error(res, "There is no daily unpaid fee to settle.");
                    rec.setDailyFeeBalance(0);
                    rec.setDailyFeePaidThrough(date);
                    break;
                case "lost":
                    if (!rec.isLost() || rec.getLostPenalty() <= 0) return error(res, "This record has no lost-book penalty.");
                    if (rec.isPaidLost()) return error(res, "This penalty is already settled.");
                    rec.freezeDailyFee(LocalDate.now());
                    rec.setPaidLost(true);
                    break;
                default:
                    return error(res, "Unknown penalty type.");
            }
            rec.recordSettlement(kind, staffName, date);
        }
        persist();
        res.put("success", true); res.put("message", "Penalty settlement confirmed by librarian.");
        return res;
    }

    /** Student penalty payment is disabled; settlement must be confirmed by staff. */
    public synchronized Map<String, Object> payPenalty(String studentId, String type,
                                                       String relatedId) {
        Map<String, Object> res = new LinkedHashMap<>();
        return error(res, "Only a librarian can confirm penalty settlement.");
    }

    private boolean refreshInventoryAndQueue() {
        Map<String, Integer> allocated = new HashMap<>();
        for (BorrowingRecord record : borrowings.values()) {
            if (record.getStatus() == BorrowingRecord.Status.ACTIVE
                    || record.getStatus() == BorrowingRecord.Status.PENDING_RETURN) {
                allocated.merge(record.getBookId(), 1, Integer::sum);
            }
        }
        Map<String, Integer> held = new HashMap<>();
        for (Reservation reservation : reservations.values()) {
            if (reservation.isActive()) {
                held.merge(reservation.getBookId(), 1, Integer::sum);
            }
        }

        boolean changed = false;
        // LinkedHashMap preserves request order when saving and loading reservations.
        for (Reservation reservation : reservations.values()) {
            if (reservation.getStatus() != Reservation.Status.WAITING) continue;
            String bookId = reservation.getBookId();
            Book book = books.get(bookId);
            if (book == null || book.getTotalCopies() == 0) {
                reservation.setStatus(Reservation.Status.CANCELED);
                changed = true;
                continue;
            }
            int used = allocated.getOrDefault(bookId, 0) + held.getOrDefault(bookId, 0);
            if (reservationPolicy.canPromote(book.getTotalCopies() - used,
                    () -> borrowingBlockedReason(reservation.getStudentId()) == null)) {
                reservation.setExpiryDate(reservationPolicy.expiryDate(LocalDate.now()).toString());
                reservation.setStatus(Reservation.Status.ACTIVE);
                held.merge(bookId, 1, Integer::sum);
                changed = true;
            }
        }

        for (Book book : books.values()) {
            int holds = held.getOrDefault(book.getBookId(), 0);
            int available = Math.max(0, book.getTotalCopies()
                    - allocated.getOrDefault(book.getBookId(), 0) - holds);
            Book.Status status = book.getTotalCopies() == 0 ? Book.Status.LOST
                    : available > 0 ? Book.Status.AVAILABLE
                    : holds > 0 ? Book.Status.RESERVED : Book.Status.BORROWED;
            if (book.getAvailableCopies() != available || book.getStatus() != status) {
                book.setAvailableCopies(available);
                book.setStatus(status);
                changed = true;
            }
        }
        return changed;
    }

    private int queuePosition(Reservation target) {
        int position = 0;
        for (Reservation reservation : reservations.values()) {
            if (reservation.getStatus() == Reservation.Status.WAITING
                    && reservation.getBookId().equals(target.getBookId())) position++;
            if (reservation == target) break;
        }
        return position;
    }

    private long countActiveBorrowings(String studentId) {
        long n = 0;
        for (BorrowingRecord r : borrowings.values()) {
            if (r.getStudentId().equals(studentId)
                    && (r.getStatus() == BorrowingRecord.Status.ACTIVE
                        || r.getStatus() == BorrowingRecord.Status.PENDING_RETURN)) n++;
        }
        return n;
    }

    private long countPendingReservations(String studentId) {
        long n = 0;
        for (Reservation r : reservations.values()) {
            if (r.getStudentId().equals(studentId) && r.isPending()) n++;
        }
        return n;
    }

    private LocalDate parseDate(String iso) {
        if (iso == null || iso.isEmpty()) return null;
        try { return LocalDate.parse(iso.trim(), DateTimeFormatter.ISO_DATE); }
        catch (Exception e) { return null; }
    }

    private static String todayIso() {
        return LocalDate.now().format(DateTimeFormatter.ISO_DATE);
    }

    private static String todayPlusDays(int days) {
        return LocalDate.now().plusDays(days).format(DateTimeFormatter.ISO_DATE);
    }

    private static String nowIso() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));
    }

    private synchronized String nextBorrowId() {
        borrowSeq = nextSequenceValue(borrowSeq, "Borrowing record");
        return String.format("BRW-%05d", borrowSeq);
    }

    private synchronized String nextReceiptNo() {
        receiptSeq = nextSequenceValue(receiptSeq, "Receipt");
        // Embedding a date prefix + persistent counter guarantees uniqueness
        // across application restarts.
        return String.format("RCP-%s-%05d",
                LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")),
                receiptSeq);
    }

    private synchronized String nextReservationId() {
        reservationSeq = nextSequenceValue(reservationSeq, "Reservation");
        return String.format("RSV-%05d", reservationSeq);
    }

    private static int nextSequenceValue(int current, String field) {
        Validation.requireNonNegative(current, field + " sequence");
        if (current == Integer.MAX_VALUE) {
            throw new IllegalStateException(field + " sequence has reached its maximum value.");
        }
        return current + 1;
    }

    private static Map<String, Object> error(Map<String, Object> res, String msg) {
        res.put("success", false);
        res.put("message", msg);
        return res;
    }
}
