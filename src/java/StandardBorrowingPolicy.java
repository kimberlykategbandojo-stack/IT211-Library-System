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
        // Any active overdue book or unsettled recorded charge blocks new loans and reservations.
        for (BorrowingRecord r : borrowings) {
            if (!r.getStudentId().equals(studentId)) continue;
            if (r.getStatus() == BorrowingRecord.Status.ACTIVE
                    || r.getStatus() == BorrowingRecord.Status.PENDING_RETURN) {
                int od = penalties.overdueDays(r, today);
                if (od > 0) {
                    return "You have an overdue book ('"
                            + bookTitle.apply(r.getBookId())
                            + "') that is " + od + " day(s) overdue. "
                            + "Please return it and settle the penalty before borrowing or reserving again.";
                }
            }
            if (r.getOverduePenalty() > 0 && !r.isOverduePaid())
                return "You have an unsettled overdue penalty for '" + bookTitle.apply(r.getBookId()) + "'. Please see the librarian.";
            if (r.getDamagePenalty() > 0 && !r.isDamagePaid())
                return "You have an unsettled damage penalty for '" + bookTitle.apply(r.getBookId()) + "'. Please see the librarian.";
            if (r.isLost() && !r.isPaidLost())
                return "You have an unresolved lost-book penalty for '" + bookTitle.apply(r.getBookId()) + "'. Please see the librarian.";
            if (r.hasOutstandingBasePenalty() || r.currentDailyUnpaidFee(today) > 0)
                return "You have an unpaid penalty for '" + bookTitle.apply(r.getBookId()) + "'. Borrowing and reservations are blocked until the librarian confirms settlement.";
        }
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
