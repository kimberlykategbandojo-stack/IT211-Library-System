import java.util.List;
import java.util.Map;
import java.util.Scanner;

/** Console application entry point. The service coordinates models, policies,
 * receipts, and persistent storage; this class handles input and presentation. */
public class LibraryConsole {

    private final Scanner input;
    private final LibraryService service;
    private String studentId;

    LibraryConsole(Scanner input, LibraryService service) {
        this.input = input;
        this.service = service;
    }

    public static void main(String[] args) {
        try (Scanner input = new Scanner(System.in)) {
            LibraryService service = new LibraryService(new FileStorage());
            LibraryConsole app = new LibraryConsole(input, service);
            app.run();
        } catch (java.io.UncheckedIOException ex) {
            System.err.println(ex.getMessage());
        }
    }

    /** After an invalid action, return to sign-in or the menu for the current student. */
    void run() {
        while (true) {
            try {
                if (studentId == null) {
                    if (!signIn()) return;
                } else if (!runMenu()) {
                    System.out.println("Goodbye.");
                    return;
                }
            } catch (IllegalArgumentException | IllegalStateException ex) {
                System.out.println("Error: " + ex.getMessage());
            } catch (java.util.NoSuchElementException endOfInput) {
                return;
            }
        }
    }

    private boolean signIn() {
        System.out.println("=== Online Library ===");
        System.out.println("1. Log in\n2. Register\n0. Exit");
        String choice = prompt("Choose an option: ");
        if ("0".equals(choice)) return false;

        Map<String, Object> account;
        if ("1".equals(choice)) {
            account = service.loginStudent(prompt("Student ID (8 digits): "));
        } else if ("2".equals(choice)) {
            String id = prompt("Student ID (8 digits): ");
            String name = prompt("Full name: ");
            String phone = prompt("Phone number: ");
            account = service.registerConsoleStudent(id, name, phone);
        } else {
            throw new IllegalArgumentException("Choose 1, 2, or 0.");
        }

        checkResult(account);
        studentId = String.valueOf(account.get("studentId"));
        System.out.println("Welcome, " + account.get("fullName") + ".");
        return true;
    }

    private boolean runMenu() {
        System.out.println("\n=== Library Menu ===");
        System.out.println("1. Browse/search books");
        System.out.println("2. Borrow a book");
        System.out.println("3. Reserve a book / join waitlist");
        System.out.println("4. View my active loans");
        System.out.println("5. Return a book");
        System.out.println("6. Extend a loan");
        System.out.println("7. View/cancel reservations or pick up a held book");
        System.out.println("8. View receipts");
        System.out.println("9. View transaction history");
        System.out.println("10. View penalties");
        System.out.println("11. View my profile");
        System.out.println("0. Exit");
        String choice = prompt("Choose an option: ");
        switch (choice) {
            case "1": browseBooks(); break;
            case "2": borrowBook(); break;
            case "3": reserveBook(); break;
            case "4": showRows("Active loans", service.getBorrowedBooks(studentId)); break;
            case "5": returnBook(); break;
            case "6": extendLoan(); break;
            case "7": reservations(); break;
            case "8": showRows("Receipts", service.getReceipts(studentId)); break;
            case "9": showRows("Transaction history", service.getTransactionHistory(studentId)); break;
            case "10": penalties(); break;
            case "11": showResult(service.getProfile(studentId)); break;
            case "0": return false;
            default: throw new IllegalArgumentException("Choose a number from 0 to 11.");
        }
        return true;
    }

    private void browseBooks() {
        String query = prompt("Search text (blank for all books): ");
        String category = prompt("Category (blank for all categories): ");
        List<Map<String, Object>> books = service.listBooks(query, category);
        System.out.println("\nBooks:");
        if (books.isEmpty()) System.out.println("No matching books found.");
        for (Map<String, Object> book : books) {
            System.out.printf("%s | %s by %s | %s | %s/%s available%n",
                    book.get("bookId"), book.get("title"), book.get("author"),
                    book.get("status"), book.get("availableCopies"), book.get("totalCopies"));
        }
    }

    private void borrowBook() {
        browseBooks();
        Map<String, Object> result = service.borrowBookWithReceipt(studentId,
                prompt("Book ID to borrow: "));
        showResult(result);
    }

    private void reserveBook() {
        browseBooks();
        showResult(service.reserveOrThrow(studentId, prompt("Book ID to reserve: ")));
    }

    private void returnBook() {
        showRows("Active loans", service.getBorrowedBooks(studentId));
        String recordId = prompt("Borrowing record ID to return: ");
        String damage = prompt("Condition (none, minor, moderate, severe): ");
        if (!List.of("none", "minor", "moderate", "severe").contains(damage.toLowerCase(java.util.Locale.ROOT))) {
            throw new IllegalArgumentException("Choose none, minor, moderate, or severe.");
        }
        showResult(service.returnBook(studentId, recordId, damage));
    }

    private void extendLoan() {
        showRows("Active loans", service.getBorrowedBooks(studentId));
        showResult(service.extendBorrowing(studentId,
                prompt("Borrowing record ID to extend: ")));
    }

    private void reservations() {
        List<Map<String, Object>> rows = service.getReservations(studentId);
        showRows("Reservations", rows);
        String action = prompt("Action (blank=back, cancel, pickup): ").toLowerCase();
        if ("cancel".equals(action)) {
            showResult(service.cancelReservation(studentId,
                    prompt("Reservation ID to cancel: ")));
        } else if ("pickup".equals(action)) {
            showResult(service.borrowReservedBook(studentId,
                    prompt("Active reservation ID to pick up: ")));
        } else if (!action.isEmpty()) {
            throw new IllegalArgumentException("Enter cancel, pickup, or leave the action blank.");
        }
    }

    private void penalties() {
        List<Map<String, Object>> rows = service.getPenalties(studentId);
        showRows("Penalties", rows);
        System.out.println("Settlement status is verified and updated by the librarian.");
    }

    private static void showRows(String title, List<Map<String, Object>> rows) {
        System.out.println("\n" + title + ":");
        if (rows.isEmpty()) {
            System.out.println("None.");
            return;
        }
        for (Map<String, Object> row : rows) System.out.println("- " + row);
    }

    private static void showResult(Map<String, Object> result) {
        checkResult(result);
        Object message = result.get("message");
        if (message != null) System.out.println(message);
        else System.out.println(result);
    }

    // Route service errors returned as maps through the same menu handler as exceptions.
    private static void checkResult(Map<String, Object> result) {
        if (Boolean.FALSE.equals(result.get("success"))) {
            throw new IllegalArgumentException(String.valueOf(result.get("message")));
        }
    }

    private String prompt(String label) {
        System.out.print(label);
        return input.nextLine().trim();
    }
}
