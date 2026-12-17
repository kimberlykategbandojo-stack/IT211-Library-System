import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fixed-width CSV with one tagged row per entity and a final counter row. */
final class CsvSnapshot {
    private static final Map<String, Integer> WIDTH = Map.of(
            "STUDENT", 6, "BOOK", 10, "BORROW", 29, "RESERVE", 10, "RECEIPT", 12, "COUNTER", 4);
    private static final int COLUMNS = WIDTH.get("BORROW");
    // Consume exactly one field and separator. Quoted fields can span physical lines.
    private static final Pattern FIELD = Pattern.compile(
            "(?:\"((?:[^\"]++|\"\")*+)\"|([^\",\\r\\n]*+))(,|\\r\\n|\\n|\\r|\\z)");

    private static String header() {
        StringBuilder row = new StringBuilder("type");
        for (int i = 1; i < COLUMNS; i++) row.append(",field").append(i);
        return row.toString();
    }

    static String encode(StringBuilder records) throws IOException {
        StringBuilder csv = new StringBuilder(header()).append("\r\n");
        for (String line : records.toString().split("\\r?\\n")) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] fields = FileStorage.splitRecord(line);
            if (fields.length != WIDTH.getOrDefault(fields[0], 0))
                throw new IOException("Unexpected record width for " + fields[0]);
            csv.append(fields[0]);
            for (int i = 1; i < COLUMNS; i++) {
                csv.append(',');
                if (i < fields.length) csv.append('"').append(fields[i].replace("\"", "\"\"")).append('"');
            }
            csv.append("\r\n");
        }
        return csv.toString();
    }

    static List<String> decode(String csv) throws IOException {
        List<String> records = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        boolean complete = false, hasBook = false;
        Matcher field = FIELD.matcher(csv);
        int offset = csv.startsWith("\ufeff") ? 1 : 0;
        for (int number = 1; offset < csv.length(); number++) {
            String error = "Invalid CSV record " + number + ": ";
            String[] row = new String[COLUMNS];
            for (int i = 0; i < COLUMNS; i++) {
                if (!field.region(offset, csv.length()).lookingAt()) throw new IOException(error + "bad quoting");
                row[i] = field.group(1) == null ? field.group(2) : field.group(1).replace("\"\"", "\"");
                if (",".equals(field.group(3)) != (i < COLUMNS - 1))
                    throw new IOException(error + "expected " + COLUMNS + " fields");
                offset = field.end();
            }
            if (number == 1) {
                if (!header().equals(String.join(",", row))) throw new IOException(error + "unknown header");
                continue;
            }
            Integer width = WIDTH.get(row[0]);
            if (complete || width == null) throw new IOException(error + "unexpected record type");
            if (row[1].isBlank() || !keys.add(row[0] + ":" + row[1]))
                throw new IOException(error + "missing or duplicate identifier");
            for (int i = width; i < COLUMNS; i++)
                if (!row[i].isEmpty()) throw new IOException(error + "unexpected extra value");
            StringJoiner record = new StringJoiner("|");
            for (int i = 0; i < width; i++) record.add(FileStorage.escape(row[i]));
            records.add(record.toString());
            if ("BOOK".equals(row[0])) hasBook = true;
            complete = "COUNTER".equals(row[0]);
        }
        if (!complete || !hasBook) throw new IOException("Incomplete CSV: missing catalog or counters");
        return records;
    }
}
