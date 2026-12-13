# Class Ownership

The ownership assignments below retain the team's existing assignments for the main application classes. Supporting classes follow the owner of the component they support; this keeps related changes and explanations together. `Shared` means the listed component owners maintain the class together.

| Java class or interface | Owner(s) | Responsibility |
|---|---|---|
| `LibraryServer` and its `ApiHandler`, `StaticHandler`, `JsonUtil`, and `JsonUtil.ValueWriter` types | Kimberly Kate G. Bandojo, Andrei V. Lotivio | HTTP routes, static files, request handling, and JSON responses |
| `LibraryConsole` | Kimberly Kate G. Bandojo, Maricar G. Dedase | Console input and presentation using `LibraryService` |
| `LibraryService` | Kimberly Kate G. Bandojo, Maricar G. Dedase | Business rules, workflows, application state, and coordination |
| `FileStorage` | Maricar G. Dedase, Ana Maria Noreen E. Goyal | Reading and writing the persistent data file |
| `Student` | Charles Angelo E. Golde, Ruth G. Bonayon | Student profile and registration data |
| `Book` | Ruth G. Bonayon, Andrei V. Lotivio | Catalog details, copy counts, and availability |
| `BorrowingRecord` | Ruth G. Bonayon, Kimberly Kate G. Bandojo | Borrowing lifecycle, return details, loss, and penalty state |
| `Reservation` | Charles Angelo E. Golde, Ana Maria Noreen E. Goyal | Reservation, waitlist, hold, expiry, and settlement state |
| `DigitalReceipt` | Charles Angelo E. Golde, Maricar G. Dedase | Saved borrowing receipt details |
| `LibraryEntity` and the `Book.Status`, `BorrowingRecord.Status`, and `Reservation.Status` enums | Shared: Student, Book, BorrowingRecord, Reservation, and DigitalReceipt owners above | Common identifiers and entity base behavior; typed model states |
| `BorrowingPolicy`, `StandardBorrowingPolicy` | Shared: LibraryService owners | Loan limits, duration, extension, and borrowing restrictions |
| `ReservationPolicy`, `StandardReservationPolicy` | Shared: LibraryService and Reservation owners | Reservation limits and pickup-window rules |
| `PenaltyPolicy`, `StandardPenaltyPolicy` | Shared: LibraryService and BorrowingRecord/Reservation owners | Standard overdue, damage, lost-book, and expired-reservation charges |
| `RegistrationPolicy`, `StandardRegistrationPolicy` | Shared: LibraryService and Student owners | Student registration checks |
| `DamageAssessment`, `NoDamageAssessment`, `MinorDamageAssessment`, `ModerateDamageAssessment`, `SevereDamageAssessment` | Shared: PenaltyPolicy owners above | Damage-condition charges selected during return inspection |
| `PayablePenalty` | Shared: LibraryService, BorrowingRecord, and Reservation owners | Common penalty-settlement contract |
| `Validation` | Shared: all Java component owners | Reusable input and state validation |

All Java types listed here are in `src/java/`. The JDK HTTP types used by `LibraryServer` are external dependencies and are not project-owned classes. The current class diagram is in `diagram/LS_Class_Diagram.drawio`.
