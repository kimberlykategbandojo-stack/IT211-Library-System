import java.time.LocalDate;
import java.util.function.Function;

final class StandardBorrowingPolicy implements BorrowingPolicy {
    @Override
    public int maxActiveBorrowings() {
        return 2;
    }

    @Override
    public int initialDays() {
        return 3;
    }

    @Override
    public int extensionDays() {
        return 2;
    }

    @Override
    public boolean canExtend(BorrowingRecord record) {
        return !record.isExtended();
    }

    @Override
    public String blockedReason(String studentId, Iterable<BorrowingRecord> borrowings,
                                Iterable<Reservation> reservations, Function<String, String> bookTitle,
                                PenaltyPolicy penalties, LocalDate today) {
        // 1. Active overdue borrowings
        for (BorrowingRecord r : borrowings) {
            if (!r.getStudentId().equals(studentId)) continue;
            if (r.getStatus() == BorrowingRecord.Status.ACTIVE) {
                int od = penalties.overdueDays(r, today);
                if (od > 0) {
                    return "You have an overdue book ('"
                            + bookTitle.apply(r.getBookId())
                            + "') that is " + od + " day(s) overdue. "
                            + "Please return it and settle the penalty before borrowing or reserving again.";
                }
            }
        }
        // 2. Unpaid lost-book penalty
        for (BorrowingRecord r : borrowings) {
            if (!r.getStudentId().equals(studentId)) continue;
            if (r.isLost() && !r.isPaidLost()) {
                return "You have an unpaid lost-book penalty of \u20B1"
                        + r.getLostPenalty()
                        + ". Please settle it before borrowing or reserving again.";
            }
        }
        // 3. Unpaid expired-reservation penalty
        for (Reservation r : reservations) {
            if (!r.getStudentId().equals(studentId)) continue;
            if (r.getStatus() == Reservation.Status.EXPIRED && !r.isPaidExpired()) {
                return "You have an unpaid expired-reservation penalty of \u20B1"
                        + r.getExpiredPenalty()
                        + ". Please settle it before borrowing or reserving again.";
            }
        }
        return null;
    }
}
