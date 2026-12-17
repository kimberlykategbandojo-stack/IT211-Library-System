import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * BorrowingRecord.java
 *
 * Stores a single borrowing transaction (active or historical).
 *
 * OOP concepts demonstrated:
 *   - Encapsulation of borrowing lifecycle fields.
 *   - Enumerated status to avoid invalid state strings.
 *   - Helpers for recording settlements and calculating the current unpaid
 *     daily fee balance.
 */
public class BorrowingRecord extends LibraryEntity {

    public enum Status {
        ACTIVE,    // Currently borrowed, not yet returned
        PENDING_RETURN, // Student requested return; librarian inspection is pending
        RETURNED,  // Returned to the library
        OVERDUE,   // Active and past the due date (computed view of ACTIVE)
        LOST       // Librarian confirmed the book as lost; a lost-book penalty is recorded
    }

    private String studentId;      // Owning student
    private String bookId;        // Borrowed book
    private String borrowDate;    // ISO date borrowed
    private String dueDate;       // ISO date due back
    private String originalDueDate;
    private boolean extended;     // Has the record been extended once already?
    private String returnDate;    // ISO date returned (null/empty if not returned)
    private String returnRequestDate;
    private Status status;        // Current state of this borrowing transaction
    private String damageCategory;// "none" | "minor" | "moderate" | "severe"
    private int damagePenalty;    // Peso amount charged for damage (0 if none)
    private int overduePenalty;   // Final overdue penalty at return time (0 if none)
    private String receiptNo;     // Receipt number associated with this record
    private boolean lost;         // True if a librarian confirmed this book as lost
    private int lostPenalty;      // Peso amount charged when the book is lost (0 if not lost)
    private String lostDate;      // ISO date the book was reported lost
    private boolean paidLost;     // True if the lost-book penalty has been settled
    private boolean overduePaid;
    private boolean damagePaid;
    private String settlementHistory = "";
    private String penaltyReason = "";
    private int otherPenalty;
    private boolean otherPaid;
    private String penaltyAssessedDate = "";
    private String dailyFeePaidThrough = "";
    private int dailyFeeBalance;

    public BorrowingRecord() {
    }

    public String getRecordId() {
        return getId();
    }

    public void setRecordId(String recordId) {
        setEntityId(recordId, "Borrowing record ID");
    }

    public String getStudentId() {
        return studentId;
    }

    public void setStudentId(String studentId) {
        this.studentId = Validation.requireStudentId(studentId);
    }

    public String getBookId() {
        return bookId;
    }

    public void setBookId(String bookId) {
        this.bookId = Validation.requireText(bookId, "Book ID");
    }

    public String getBorrowDate() {
        return borrowDate;
    }

    public void setBorrowDate(String borrowDate) {
        String date = Validation.requireDate(borrowDate, "Borrow date");
        Validation.requireOrderedDates(date, dueDate, "Due date cannot be before borrow date.");
        Validation.requireOrderedDates(date, returnDate, "Return date cannot be before borrow date.");
        Validation.requireOrderedDates(date, lostDate, "Lost date cannot be before borrow date.");
        this.borrowDate = date;
    }

    public String getDueDate() {
        return dueDate;
    }

    public void setDueDate(String dueDate) {
        String date = Validation.requireDate(dueDate, "Due date");
        Validation.requireOrderedDates(borrowDate, date, "Due date cannot be before borrow date.");
        this.dueDate = date;
    }
    public String getOriginalDueDate() { return originalDueDate == null || originalDueDate.isEmpty() ? dueDate : originalDueDate; }
    public void setOriginalDueDate(String value) { originalDueDate = Validation.optionalDate(value, "Original due date"); }

    public boolean isExtended() {
        return extended;
    }

    public void setExtended(boolean extended) {
        if (this.extended && !extended) {
            throw new IllegalArgumentException("A borrowing extension cannot be undone.");
        }
        this.extended = extended;
    }

    public String getReturnDate() {
        return returnDate;
    }

    public void setReturnDate(String returnDate) {
        String date = Validation.optionalDate(returnDate, "Return date");
        Validation.requireOrderedDates(borrowDate, date, "Return date cannot be before borrow date.");
        if (status == Status.RETURNED && date.isEmpty()) {
            throw new IllegalArgumentException("A returned borrowing must keep its return date.");
        }
        if (!date.isEmpty() && lost) {
            throw new IllegalArgumentException("A lost borrowing cannot also have a return date.");
        }
        this.returnDate = date;
    }

    public String getReturnRequestDate() { return returnRequestDate == null ? "" : returnRequestDate; }
    public void setReturnRequestDate(String value) { returnRequestDate = Validation.optionalDate(value, "Return request date"); }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        Status value = Validation.requireValue(status, "Borrowing status");
        if ((this.status == Status.RETURNED || this.status == Status.LOST) && value != this.status) {
            throw new IllegalArgumentException("A completed borrowing cannot be reopened or changed.");
        }
        if (this.status == Status.PENDING_RETURN && value != Status.PENDING_RETURN && value != Status.RETURNED) {
            throw new IllegalArgumentException("A pending return can only be confirmed as returned.");
        }
        if (value == Status.LOST && !lost) {
            throw new IllegalArgumentException("Set the lost flag before marking a borrowing as lost.");
        }
        if (value == Status.LOST && (lostDate == null || lostDate.isEmpty())) {
            throw new IllegalArgumentException("A lost borrowing must have a lost date.");
        }
        if (value == Status.RETURNED && (returnDate == null || returnDate.isEmpty())) {
            throw new IllegalArgumentException("A returned borrowing must have a return date.");
        }
        this.status = value;
    }

    public String getDamageCategory() {
        return damageCategory;
    }

    public void setDamageCategory(String damageCategory) {
        String category = Validation.requireText(damageCategory, "Damage category").toLowerCase();
        if (!category.matches("none|minor|moderate|severe")) {
            throw new IllegalArgumentException("Damage category must be none, minor, moderate, or severe.");
        }
        this.damageCategory = category;
    }

    public int getDamagePenalty() {
        return damagePenalty;
    }

    public void setDamagePenalty(int damagePenalty) {
        this.damagePenalty = Validation.requireNonNegative(damagePenalty, "Damage penalty");
    }

    public int getOverduePenalty() {
        return overduePenalty;
    }

    public void setOverduePenalty(int overduePenalty) {
        this.overduePenalty = Validation.requireNonNegative(overduePenalty, "Overdue penalty");
    }

    public String getReceiptNo() {
        return receiptNo;
    }

    public void setReceiptNo(String receiptNo) {
        this.receiptNo = Validation.requireText(receiptNo, "Receipt number");
    }

    public static Status statusFromString(String s) {
        if (s == null || s.trim().isEmpty()) {
            throw new IllegalArgumentException("Borrowing status must not be empty.");
        }
        try {
            return Status.valueOf(s.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid borrowing status: " + s, ex);
        }
    }

    public boolean isLost() {
        return lost;
    }

    public void setLost(boolean lost) {
        if (this.lost && !lost) {
            throw new IllegalArgumentException("A lost-book report cannot be undone.");
        }
        if (lost && returnDate != null && !returnDate.isEmpty()) {
            throw new IllegalArgumentException("A returned borrowing cannot be marked as lost.");
        }
        this.lost = lost;
    }

    public int getLostPenalty() {
        return lostPenalty;
    }

    public void setLostPenalty(int lostPenalty) {
        this.lostPenalty = Validation.requireNonNegative(lostPenalty, "Lost-book penalty");
    }

    public String getLostDate() {
        return lostDate;
    }

    public void setLostDate(String lostDate) {
        String date = Validation.optionalDate(lostDate, "Lost date");
        Validation.requireOrderedDates(borrowDate, date, "Lost date cannot be before borrow date.");
        if (status == Status.LOST && date.isEmpty()) {
            throw new IllegalArgumentException("A lost borrowing must keep its lost date.");
        }
        if (!date.isEmpty() && !lost) {
            throw new IllegalArgumentException("Set the lost flag before recording a lost date.");
        }
        this.lostDate = date;
    }

    public boolean isPaidLost() {
        return paidLost;
    }

    public boolean isOverduePaid() { return overduePaid; }
    public void setOverduePaid(boolean value) { overduePaid = value; }
    public boolean isDamagePaid() { return damagePaid; }
    public void setDamagePaid(boolean value) { damagePaid = value; }
    public String getSettlementHistory() { return settlementHistory; }
    public void recordSettlement(String type, String staffName, String date) {
        String entry = type + " confirmed by " + staffName + " on " + date;
        settlementHistory = settlementHistory.isEmpty() ? entry : settlementHistory + "; " + entry;
    }
    public void recordSettlementHistory(String history) { settlementHistory = history == null ? "" : history; }
    public String getPenaltyReason() { return penaltyReason == null ? "" : penaltyReason; }
    public void setPenaltyReason(String value) { penaltyReason = value == null ? "" : value.trim(); }
    public int getOtherPenalty() { return otherPenalty; }
    public void setOtherPenalty(int value) { otherPenalty = Validation.requireNonNegative(value, "Other penalty"); }
    public boolean isOtherPaid() { return otherPaid; }
    public void setOtherPaid(boolean value) { otherPaid = value; }
    public String getPenaltyAssessedDate() { return penaltyAssessedDate == null ? "" : penaltyAssessedDate; }
    public void setPenaltyAssessedDate(String value) { penaltyAssessedDate = Validation.optionalDate(value, "Penalty assessed date"); }
    public String getDailyFeePaidThrough() { return dailyFeePaidThrough == null ? "" : dailyFeePaidThrough; }
    public void setDailyFeePaidThrough(String value) { dailyFeePaidThrough = Validation.optionalDate(value, "Daily fee settlement date"); }
    public int getDailyFeeBalance() { return dailyFeeBalance; }
    public void setDailyFeeBalance(int value) { dailyFeeBalance = Validation.requireNonNegative(value, "Daily unpaid fee balance"); }
    public boolean hasOutstandingBasePenalty() {
        return (overduePenalty > 0 && !overduePaid) || (damagePenalty > 0 && !damagePaid)
                || (lostPenalty > 0 && !paidLost) || (otherPenalty > 0 && !otherPaid);
    }
    public int currentDailyUnpaidFee(LocalDate today) {
        if (!hasOutstandingBasePenalty() && dailyFeeBalance == 0) return 0;
        String base = getPenaltyAssessedDate().isEmpty() ? getLostDate() : getPenaltyAssessedDate();
        if (base.isEmpty()) return 0;
        LocalDate start = LocalDate.parse(base);
        if (!getDailyFeePaidThrough().isEmpty()) {
            LocalDate paidThrough = LocalDate.parse(getDailyFeePaidThrough());
            if (paidThrough.isAfter(start)) start = paidThrough;
        }
        return dailyFeeBalance + (int) Math.max(0, ChronoUnit.DAYS.between(start, today) * 5);
    }

    public void setPaidLost(boolean paidLost) {
        if (this.paidLost && !paidLost) {
            throw new IllegalArgumentException("A settled lost-book penalty cannot be unpaid.");
        }
        this.paidLost = paidLost;
    }

    public void freezeDailyFee(LocalDate today) {
        dailyFeeBalance = currentDailyUnpaidFee(today);
        setDailyFeePaidThrough(today.toString());
    }

    @Override
    void appendStorageRecord(StringBuilder sb) {
        sb.append("BORROW")
          .append('|').append(FileStorage.escape(getRecordId()))
          .append('|').append(FileStorage.escape(getStudentId()))
          .append('|').append(FileStorage.escape(getBookId()))
          .append('|').append(FileStorage.escape(getBorrowDate()))
          .append('|').append(FileStorage.escape(getDueDate()))
          .append('|').append(isExtended())
          .append('|').append(FileStorage.escape(getReturnDate()))
          .append('|').append(getStatus().name())
          .append('|').append(FileStorage.escape(getDamageCategory()))
          .append('|').append(getDamagePenalty())
          .append('|').append(getOverduePenalty())
          .append('|').append(FileStorage.escape(getReceiptNo()))
          .append('|').append(isLost())
          .append('|').append(getLostPenalty())
          .append('|').append(FileStorage.escape(getLostDate()))
          .append('|').append(isPaidLost())
          .append("|false") // Reserved legacy column for retired student lost reports
          .append('|').append(isOverduePaid())
          .append('|').append(isDamagePaid())
          .append('|').append(FileStorage.escape(getSettlementHistory()))
          .append('|').append(FileStorage.escape(getReturnRequestDate()))
          .append('|').append(FileStorage.escape(getPenaltyReason()))
          .append('|').append(getOtherPenalty())
          .append('|').append(isOtherPaid())
          .append('|').append(FileStorage.escape(getPenaltyAssessedDate()))
          .append('|').append(FileStorage.escape(getDailyFeePaidThrough()))
          .append('|').append(getDailyFeeBalance())
          .append('|').append(FileStorage.escape(getOriginalDueDate()))
          .append('\n');
    }
}
