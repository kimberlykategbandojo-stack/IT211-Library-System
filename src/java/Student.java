/**
 * Student.java
 *
 * Represents a registered student of the Online Library System.
 *
 * OOP concepts demonstrated:
 *   - Encapsulation: all fields are private and exposed only through getters/setters.
 *   - Single responsibility: this class only models student identity data.
 */
public class Student extends LibraryEntity {

    private String fullName;      // Full legal name
    private String phone;         // Contact number
    private boolean agreedTerms;  // Whether the student accepted the Terms and Conditions
    private String registeredAt;  // ISO-8601 timestamp of registration

    public Student() {
    }

    public Student(String studentId, String fullName, String phone,
                   boolean agreedTerms, String registeredAt) {
        setStudentId(studentId);
        setFullName(fullName);
        setPhone(phone);
        setAgreedTerms(agreedTerms);
        setRegisteredAt(registeredAt);
    }

    public String getStudentId() {
        return getId();
    }

    public void setStudentId(String studentId) {
        String id = Validation.requireStudentId(studentId);
        setEntityId(id, "Student ID");
    }

    @Override
    public void setId(String id) {
        setStudentId(id);
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = Validation.requireFullName(fullName);
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = Validation.requirePhone(phone);
    }

    public boolean isAgreedTerms() {
        return agreedTerms;
    }

    public void setAgreedTerms(boolean agreedTerms) {
        if (!agreedTerms) {
            throw new IllegalArgumentException("A registered student must agree to the Terms and Conditions.");
        }
        this.agreedTerms = agreedTerms;
    }

    public String getRegisteredAt() {
        return registeredAt;
    }

    public void setRegisteredAt(String registeredAt) {
        this.registeredAt = Validation.requireTimestamp(registeredAt, "Registration timestamp");
    }

    @Override
    void appendStorageRecord(StringBuilder sb) {
        sb.append("STUDENT")
          .append('|').append(FileStorage.escape(getStudentId()))
          .append('|').append(FileStorage.escape(getFullName()))
          .append('|').append(FileStorage.escape(getPhone()))
          .append('|').append(isAgreedTerms())
          .append('|').append(FileStorage.escape(getRegisteredAt()))
          .append('\n');
    }
}
