import java.time.LocalDate;
import java.util.function.Function;

/** Loan limits, durations, renewal eligibility, and borrowing privileges. */
public interface BorrowingPolicy {
    int maxActiveBorrowings();
    int initialDays();
    int extensionDays();
    boolean canExtend(BorrowingRecord record);

    /** Returns the reason privileges are blocked, or null if they are available. */
    String blockedReason(String studentId, Iterable<BorrowingRecord> borrowings,
                         Iterable<Reservation> reservations, Function<String, String> bookTitle,
                         PenaltyPolicy penalties, LocalDate today);
}
