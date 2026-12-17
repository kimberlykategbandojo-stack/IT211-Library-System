import java.io.IOException;
import java.util.List;

/** Snapshot boundary for the escaped logical records produced by library entities. */
public interface LibraryStorage {
    List<String> readAllLines() throws IOException;
    void saveAll(StringBuilder records) throws IOException;
    default boolean needsMigration() { return false; }
}
