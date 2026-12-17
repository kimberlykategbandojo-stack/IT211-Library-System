import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** UTF-8 CSV snapshots. The original pipe encoding remains the entity interchange format. */
public class FileStorage implements LibraryStorage {
    private final Path csv;
    private final Path legacy;
    private boolean migrating;

    public FileStorage() { this(Path.of("data")); }

    public FileStorage(Path directory) {
        csv = directory.resolve("library-data.csv");
        legacy = directory.resolve("library-data.txt");
    }

    @Override
    public boolean needsMigration() { return migrating; }

    @Override
    public synchronized List<String> readAllLines() throws IOException {
        migrating = false;
        if (!Files.notExists(csv)) return CsvSnapshot.decode(Files.readString(csv));
        if (!Files.notExists(legacy)) {
            System.out.println("CSV missing. Importing " + legacy + " and retaining the original.");
            List<String> lines = Files.readAllLines(legacy);
            if (lines.stream().noneMatch(line -> line.startsWith("BOOK|"))
                    || lines.stream().noneMatch(line -> line.startsWith("COUNTER|")))
                throw new IOException("Incomplete legacy library file: " + legacy);
            migrating = true;
            return lines;
        }
        System.out.println("No library data file found. Creating " + csv + " with the sample catalog.");
        return List.of();
    }

    /** Replace only after the complete snapshot has been written beside the destination. */
    @Override
    public synchronized void saveAll(StringBuilder content) throws IOException {
        if (content == null) throw new IllegalArgumentException("Storage content must not be null.");
        String snapshot = CsvSnapshot.encode(content);
        Files.createDirectories(csv.getParent());
        Path temp = Files.createTempFile(csv.getParent(), "library-", ".tmp");
        try {
            Files.writeString(temp, snapshot);
            Files.move(temp, csv, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            migrating = false;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public boolean exists() { return Files.exists(csv) || Files.exists(legacy); }

    // ---------------------------------------------------------------- escape
    /** Escape a field value so it can safely be stored between pipe characters. */
    public static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '|':  sb.append("\\p");  break;
                case '\n': sb.append("\\n");  break;
                case '\r': sb.append("\\r");  break;
                default:   sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Reverse of {@link #escape}. */
    public static String unescape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(i + 1);
                switch (n) {
                    case '\\': sb.append('\\'); i += 2; break;
                    case 'p':  sb.append('|');  i += 2; break;
                    case 'n':  sb.append('\n'); i += 2; break;
                    case 'r':  sb.append('\r'); i += 2; break;
                    default:   sb.append(c); i++; break;
                }
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    /** Split a stored record line on the unescaped pipe delimiter. */
    public static String[] splitRecord(String line) {
        List<String> parts = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < line.length()) {
            char c = line.charAt(i);
            if (c == '\\' && i + 1 < line.length()) {
                char n = line.charAt(i + 1);
                if (n == '\\' || n == 'p' || n == 'n' || n == 'r') {
                    sb.append(c).append(n);
                    i += 2;
                    continue;
                }
            }
            if (c == '|') {
                parts.add(unescape(sb.toString()));
                sb.setLength(0);
                i++;
            } else {
                sb.append(c);
                i++;
            }
        }
        parts.add(unescape(sb.toString()));
        return parts.toArray(new String[0]);
    }
}
