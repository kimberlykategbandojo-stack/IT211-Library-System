import java.time.LocalDate;

/** Calculates overdue days and determines charges in whole pesos. */
public interface PenaltyPolicy {
    int overdueDays(BorrowingRecord record, LocalDate today);
    int overdueCharge(int overdueDays);
    /** Throws IllegalArgumentException for unsupported damage categories. */
    int damageCharge(String category);
    int lostBookCharge();
    int expiredReservationCharge();
}
