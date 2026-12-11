import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;

final class StandardPenaltyPolicy implements PenaltyPolicy {
    private static final int DAILY_RATE = 20;
    private static final Map<String, DamageAssessment> DAMAGE_ASSESSMENTS = Map.of(
            "none", new NoDamageAssessment(),
            "minor", new MinorDamageAssessment(),
            "moderate", new ModerateDamageAssessment(),
            "severe", new SevereDamageAssessment());

    @Override
    public int overdueDays(BorrowingRecord record, LocalDate today) {
        if (record.getStatus() == BorrowingRecord.Status.LOST) {
            return record.getOverduePenalty() / DAILY_RATE;
        }
        LocalDate end = today;
        if (record.getStatus() == BorrowingRecord.Status.RETURNED) {
            if (record.getReturnDate().isBlank()) return record.getOverduePenalty() / DAILY_RATE;
            end = LocalDate.parse(record.getReturnDate());
        }
        if (record.getDueDate().isBlank()) return 0;
        return (int) Math.max(0, ChronoUnit.DAYS.between(LocalDate.parse(record.getDueDate()), end));
    }

    @Override
    public int overdueCharge(int overdueDays) {
        return overdueDays * DAILY_RATE;
    }

    @Override
    public int damageCharge(String category) {
        DamageAssessment assessment = DAMAGE_ASSESSMENTS.get(category);
        if (assessment == null) {
            throw new IllegalArgumentException(
                    "Invalid damage category. Use: none, minor, moderate, severe.");
        }
        return assessment.charge();
    }

    @Override
    public int lostBookCharge() {
        return 1000;
    }

    @Override
    public int expiredReservationCharge() {
        return 50;
    }
}
