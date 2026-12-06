/**
 * LibraryEntity.java
 *
 * Base type for data entities in the library system.
 *
 * Each subclass keeps its domain-specific ID name (studentId, bookId,
 * recordId, reservationId, or receiptNo), while the shared stored ID and
 * access behavior are defined once in this abstract base class.
 */
public abstract class LibraryEntity {

    private String id;

    abstract void appendStorageRecord(StringBuilder sb);

    protected LibraryEntity() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        setEntityId(id, "Entity ID");
    }

    protected final void setEntityId(String id, String fieldName) {
        this.id = Validation.requireText(id, fieldName);
    }
}
