import java.awt.*;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** Student desktop client. LibraryService owns all transactions and eligibility decisions. */
public final class LibrarySwing {
    private static final Color NAVY = new Color(24, 48, 73);
    private static final Color TEAL = new Color(0, 105, 97);
    private static final Color PAPER = new Color(243, 247, 250);
    private final LibraryService service;
    private final JFrame window = new JFrame("IT211 | Library");
    private final JLabel status = label(" ", 14, TEAL);
    private final JTextField search = new JTextField(22);
    private final JComboBox<String> category = new JComboBox<>();
    private final JPanel content = panel(new BorderLayout(0, 12));
    private final JTable table = new JTable();
    private String studentId;
    private String token;
    private boolean busy;
    private Runnable refresh;

    public static void main(String[] args) {
        try {
            LibraryService service = new LibraryService(new FileStorage());
            SwingUtilities.invokeLater(() -> new LibrarySwing(service).open());
        } catch (RuntimeException ex) {
            SwingUtilities.invokeLater(() -> error(null, ex.getMessage()));
        }
    }

    LibrarySwing(LibraryService service) {
        this.service = service;
        window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        window.setMinimumSize(new Dimension(850, 540));
        window.setSize(1080, 680);
        window.setLocationRelativeTo(null);
        table.setRowHeight(34);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoCreateRowSorter(true);
        table.setShowVerticalLines(false);
        table.setGridColor(PAPER);
        table.setSelectionBackground(new Color(203, 237, 230));
        table.setSelectionForeground(NAVY);
        table.setFont(new Font("Dialog", Font.PLAIN, 14));
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setPreferredSize(new Dimension(0, 36));
        search.addActionListener(e -> { if (!busy) catalog(); });
        status.setBorder(BorderFactory.createEmptyBorder(6, 18, 14, 18));
    }

    void open() {
        account(false);
        window.setVisible(true);
    }

    private static JPanel panel(LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setBackground(PAPER);
        return p;
    }

    private static JLabel label(String text, int size, Color color) {
        JLabel l = new JLabel(text);
        l.setForeground(color);
        l.setFont(new Font("Dialog", Font.BOLD, size));
        return l;
    }

    private JButton button(String title, Runnable action) {
        JButton b = new JButton(title);
        b.setBackground(TEAL);
        b.setForeground(Color.WHITE);
        b.setFont(new Font("Dialog", Font.BOLD, 14));
        b.setBorder(BorderFactory.createEmptyBorder(11, 16, 11, 16));
        b.addActionListener(e -> { if (!busy) action.run(); });
        return b;
    }

    private static void error(Component parent, String message) {
        JOptionPane.showMessageDialog(parent, message, "Library error", JOptionPane.ERROR_MESSAGE);
    }

    // Disk reads and snapshot writes run off the Swing event dispatch thread.
    private <T> void run(Supplier<T> operation, Consumer<T> display) {
        if (busy) return;
        busy = true;
        window.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        window.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() { return operation.get(); }
            @Override protected void done() {
                busy = false;
                window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
                window.setCursor(Cursor.getDefaultCursor());
                try {
                    display.accept(get());
                } catch (ExecutionException ex) {
                    error(window, ex.getCause().getMessage());
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    error(window, "Operation interrupted.");
                }
            }
        }.execute();
    }

    private static Map<String, Object> checked(Map<String, Object> result) {
        if (Boolean.FALSE.equals(result.get("success")))
            throw new IllegalArgumentException(String.valueOf(result.get("message")));
        return result;
    }

    private void account(boolean registering) {
        JPanel screen = panel(new GridBagLayout());
        JPanel card = panel(new GridLayout(0, 1, 0, 5));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createEmptyBorder(24, 34, 24, 34));
        card.add(label("IT211    /    STUDENT LIBRARY", 13, TEAL));
        card.add(label(registering ? "Create an account" : "Student sign in", 25, NAVY));
        JTextField id = new JTextField(27), name = new JTextField(), phone = new JTextField();
        card.add(label("Student ID (8 digits)", 14, NAVY));
        card.add(id);
        if (registering) {
            card.add(label("Full name", 14, NAVY));
            card.add(name);
            card.add(label("Phone number", 14, NAVY));
            card.add(phone);
        }
        JButton submit = button(registering ? "Register" : "Sign in", () -> {
            String number = id.getText().trim(), fullName = name.getText().trim(), contact = phone.getText().trim();
            run(() -> checked(registering ? service.registerConsoleStudent(number, fullName, contact)
                    : service.loginStudent(number)), this::dashboard);
        });
        card.add(submit);
        JButton toggle = button(registering ? "Back to sign in" : "Create account", () -> account(!registering));
        toggle.setBackground(NAVY);
        card.add(toggle);
        screen.add(card);
        window.setContentPane(screen);
        window.getRootPane().setDefaultButton(submit);
        window.revalidate();
        window.repaint();
        id.requestFocusInWindow();
    }

    private void dashboard(Map<String, Object> user) {
        studentId = (String) user.get("studentId");
        token = (String) user.get("token");
        JPanel screen = panel(new BorderLayout());
        JPanel banner = panel(new BorderLayout());
        banner.setBackground(NAVY);
        banner.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
        banner.add(label("IT211   /   Library", 22, Color.WHITE), BorderLayout.WEST);
        banner.add(label(user.get("fullName") + "    ·    " + studentId, 15, Color.WHITE), BorderLayout.EAST);
        screen.add(banner, BorderLayout.NORTH);
        JPanel side = panel(new GridLayout(0, 1, 0, 8));
        side.setBorder(BorderFactory.createEmptyBorder(20, 16, 20, 0));
        side.add(button("Catalog", this::catalog));
        side.add(button("My loans", this::loans));
        side.add(button("Reservations", this::reservations));
        side.add(button("Receipts", this::receipts));
        side.add(button("History", this::history));
        side.add(button("Penalties", this::penalties));
        side.add(button("Profile", this::profile));
        JButton logout = button("Sign out", () -> {
            service.destroySession(token);
            studentId = token = null;
            content.removeAll();
            table.setModel(new DefaultTableModel());
            refresh = null;
            search.setText("");
            account(false);
        });
        logout.setBackground(NAVY);
        side.add(logout);
        JPanel rail = panel(new BorderLayout());
        rail.add(side, BorderLayout.NORTH);
        screen.add(rail, BorderLayout.WEST);
        content.setBorder(BorderFactory.createEmptyBorder(20, 20, 10, 20));
        screen.add(content, BorderLayout.CENTER);
        screen.add(status, BorderLayout.SOUTH);
        window.setContentPane(screen);
        window.getRootPane().setDefaultButton(null);
        status.setText("Choose a book to borrow or reserve.");
        window.revalidate();
        window.repaint();
        run(service::listCategories, categories -> {
            category.removeAllItems();
            category.addItem("All");
            categories.forEach(category::addItem);
            catalog();
        });
    }

    private void catalog() {
        String query = search.getText().trim(), filter = (String) category.getSelectedItem();
        JPanel filters = panel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filters.add(new JLabel("Title or author"));
        filters.add(search);
        filters.add(category);
        filters.add(button("Search", this::catalog));
        run(() -> service.listBooks(query, filter), rows ->
            showTable("Catalog", rows, this::catalog, filters,
                    "Book ID|Title|Author|Category|Available|Total",
                    "bookId|title|author|category|availableCopies|totalCopies",
                    action("Borrow", id -> service.borrowBookWithReceipt(studentId, id)),
                    action("Reserve / join waitlist", id -> service.reserveOrThrow(studentId, id))));
    }

    private void loans() {
        run(() -> service.getBorrowedBooks(studentId), rows ->
            showTable("My loans", rows, this::loans, null,
                    "Loan ID|Title|Status|Due date|Extend to",
                    "recordId|bookTitle|computedStatus|dueDate|extensionPreview",
                    action("Extend", id -> service.extendBorrowing(studentId, id)),
                    action("Request return", id -> service.requestReturn(studentId, id))));
    }

    private void reservations() {
        run(() -> service.getReservations(studentId), rows ->
            showTable("Reservations", rows, this::reservations, null,
                    "Request ID|Title|Status|Queue position|Pickup by",
                    "reservationId|bookTitle|status|queuePosition|expiryDate",
                    action("Pick up", id -> service.borrowReservedBook(studentId, id)),
                    action("Cancel reservation", id -> service.cancelReservation(studentId, id))));
    }

    private void receipts() {
        run(() -> service.getReceipts(studentId), rows ->
            showTable("Receipts", rows, this::receipts, null,
                    "Receipt|Title|Issued|Due date|Status",
                    "receiptNo|bookTitle|borrowDateTime|dueDate|status"));
    }

    private void history() {
        run(() -> service.getTransactionHistory(studentId), rows ->
            showTable("History", rows, this::history, null,
                    "Title|Loan ID|Request ID|Borrowed|Reserved|Status",
                    "bookTitle|recordId|reservationId|borrowDate|reserveDate|status"));
    }

    private void penalties() {
        run(() -> service.getPenalties(studentId), rows ->
            showTable("Penalties", rows, this::penalties, null,
                    "Title|Reason|Total (PHP)|Settlement",
                    "bookTitle|penaltyReason|totalPenalty|settlementStatus"));
    }

    private void profile() {
        run(() -> checked(service.getProfile(studentId)), p ->
            JOptionPane.showMessageDialog(window, new Object[]{
                    p.get("fullName") + "  ·  " + p.get("studentId"),
                    "Phone: " + p.get("phone"), "Registered: " + p.get("registeredAt"),
                    "Loans: " + p.get("activeBorrowings") + " / " + p.get("maxBorrowings"),
                    "Pending reservations: " + p.get("pendingReservations") + " / " + p.get("maxReservations"),
                    p.get("blockReason")}, "My profile", JOptionPane.INFORMATION_MESSAGE));
    }

    // Actionable views place the service-provided ID in column zero. JTable resolves sorted rows.
    private JButton action(String title, Function<String, Map<String, Object>> operation) {
        return button(title, () -> {
            int row = table.getSelectedRow();
            if (row < 0) {
                error(window, "Select a row first.");
                return;
            }
            String id = String.valueOf(table.getValueAt(row, 0));
            String book = String.valueOf(table.getValueAt(row, 1));
            if (JOptionPane.showConfirmDialog(window, title + " — " + book + "?",
                    "Confirm action", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
            run(() -> checked(operation.apply(id)), result -> {
                String message = String.valueOf(result.get("message"));
                if (result.containsKey("receiptNo"))
                    message += "   Receipt " + result.get("receiptNo") + "   ·   Due " + result.get("dueDate");
                refresh.run();
                JOptionPane.showMessageDialog(window, message, title, JOptionPane.INFORMATION_MESSAGE);
            });
        });
    }

    private void showTable(String title, List<Map<String, Object>> rows, Runnable reload, JPanel filters,
                           String headings, String fields, JButton... actions) {
        refresh = reload;
        String[] keys = fields.split("[|]");
        DefaultTableModel model = new DefaultTableModel(headings.split("[|]"), 0) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };
        for (Map<String, Object> row : rows) {
            Object[] values = new Object[keys.length];
            for (int i = 0; i < keys.length; i++) values[i] = row.get(keys[i]);
            model.addRow(values);
        }
        table.setModel(model);
        for (int i = 0; i < keys.length; i++) {
            String key = keys[i];
            int width = key.equals("bookTitle") || key.equals("title") ? 230
                    : key.equals("receiptNo") || key.equals("borrowDateTime") ? 190 : 130;
            table.getColumnModel().getColumn(i).setPreferredWidth(width);
        }
        content.removeAll();
        JPanel top = panel(new BorderLayout(0, 12));
        top.add(label(title, 24, NAVY), BorderLayout.WEST);
        top.add(button("Refresh", reload), BorderLayout.EAST);
        if (filters != null) top.add(filters, BorderLayout.SOUTH);
        content.add(top, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(table);
        scroll.getViewport().setBackground(Color.WHITE);
        content.add(scroll, BorderLayout.CENTER);
        JPanel bar = panel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        for (JButton action : actions) bar.add(action);
        bar.add(button("View details", () -> {
            int row = table.getSelectedRow();
            if (row < 0) {
                error(window, "Select a row first.");
                return;
            }
            StringBuilder details = new StringBuilder();
            for (int i = 0; i < table.getColumnCount(); i++) {
                Object value = table.getValueAt(row, i);
                if (value != null) details.append(table.getColumnName(i)).append(": ").append(value).append('\n');
            }
            JTextArea text = new JTextArea(details.toString(), 10, 40);
            text.setEditable(false);
            text.setLineWrap(true);
            text.setWrapStyleWord(true);
            text.setCaretPosition(0);
            JOptionPane.showMessageDialog(window, new JScrollPane(text), title, JOptionPane.PLAIN_MESSAGE);
        }));
        content.add(bar, BorderLayout.SOUTH);
        status.setText(rows.isEmpty() ? "No records to display." : rows.size() + " records   ·   Select a row for details or actions.");
        content.revalidate();
        content.repaint();
    }
}
