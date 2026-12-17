import java.time.LocalDate;
import java.util.function.Function;

/** Loan limits, durations, renewal eligibility, and borrowing privileges. */
public interface BorrowingPolicy {
    int maxActiveBorrowings();
    int initialDays();
    int extensionDays();
    boolean canExtend(BorrowingRecord record);

    /** A null reason means that both the web and console clients may request an extension. */
    default String extensionRejection(BorrowingRecord loan, PenaltyPolicy penalties, LocalDate today) {
        if (loan.getStatus() != BorrowingRecord.Status.ACTIVE)
            return "Only active borrowings can be extended.";
        if (!canExtend(loan)) return "This loan is not eligible for another extension.";
        if (penalties.overdueDays(loan, today) > extensionDays())
            return "The extension window has passed. The book is more than " + extensionDays() + " days overdue.";
        return null;
    }

    /** The preview and the committed extension use the same due date. */
    default LocalDate extendedDueDate(BorrowingRecord loan) {
        return LocalDate.parse(loan.getDueDate()).plusDays(extensionDays());
    }

    /** Returns the reason privileges are blocked, or null if they are available. */
    String blockedReason(String studentId, Iterable<BorrowingRecord> borrowings,
                         Iterable<Reservation> reservations, Function<String, String> bookTitle,
                         PenaltyPolicy penalties, LocalDate today);
}
