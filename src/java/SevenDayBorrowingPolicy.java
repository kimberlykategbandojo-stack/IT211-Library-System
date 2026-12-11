import java.time.LocalDate;
import java.util.function.Function;

/** Gives borrowers seven days for an initial loan under the standard borrowing rules. */
public final class SevenDayBorrowingPolicy implements BorrowingPolicy {
    private final BorrowingPolicy standard = new StandardBorrowingPolicy();

    @Override
    public int maxActiveBorrowings() {
        return standard.maxActiveBorrowings();
    }

    @Override
    public int initialDays() {
        return 7;
    }

    @Override
    public int extensionDays() {
        return standard.extensionDays();
    }

    @Override
    public boolean canExtend(BorrowingRecord record) {
        return standard.canExtend(record);
    }

    @Override
    public String blockedReason(String studentId, Iterable<BorrowingRecord> borrowings,
                                Iterable<Reservation> reservations, Function<String, String> bookTitle,
                                PenaltyPolicy penalties, LocalDate today) {
        return standard.blockedReason(studentId, borrowings, reservations, bookTitle, penalties, today);
    }
}