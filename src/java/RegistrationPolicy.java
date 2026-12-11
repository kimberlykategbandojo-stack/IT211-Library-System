/** Admission checks for new student accounts. */
public interface RegistrationPolicy {
    /** Returns the rejection message, or null if registration can proceed. */
    String rejectionReason(String studentId, String fullName, String phone, boolean agreed);
}
