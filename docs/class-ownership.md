# Class Ownership

Each team member is responsible for implementing and being able to explain their assigned classes. The assignments below should be reviewed and agreed on by the group.

| Class | Owner |
|---|---|
| `LibraryServer`, `ApiHandler`, `StaticHandler`, `JsonUtil`, and `JsonUtil.ValueWriter` | Kimberly Kate G. Bandojo, Andrei V. Lotivio |
| `LibraryConsole` | Kimberly Kate G. Bandojo, Maricar G. Dedase |
| `LibraryService` | Kimberly Kate G. Bandojo, Maricar G. Dedase |
| `FileStorage` | Maricar G. Dedase, Ana Maria Noreen E. Goyal |
| `Student` | Charles Angelo E. Golde, Ruth G. Bonayon |
| `Book` | Ruth G. Bonayon, Andrei V. Lotivio |
| `BorrowingRecord` | Ruth G. Bonayon, Kimberly Kate G. Bandojo |
| `Reservation` | Charles Angelo E. Golde, Ana Maria Noreen E. Goyal |
| `DigitalReceipt` | Charles Angelo E. Golde, Maricar G. Dedase |
| `LibraryEntity`, `Book.Status`, `BorrowingRecord.Status`, and `Reservation.Status` | Shared by the owners of the related model classes above |
| `BorrowingPolicy`, `StandardBorrowingPolicy` | Shared by the `LibraryService` owners |
| `ReservationPolicy`, `StandardReservationPolicy` | Shared by the `LibraryService` and `Reservation` owners |
| `PenaltyPolicy`, `StandardPenaltyPolicy` | Shared by the `LibraryService`, `BorrowingRecord`, and `Reservation` owners |
| `RegistrationPolicy`, `StandardRegistrationPolicy` | Shared by the `LibraryService` and `Student` owners |
| `DamageAssessment`, `NoDamageAssessment`, `MinorDamageAssessment`, `ModerateDamageAssessment`, and `SevereDamageAssessment` | Shared by the `PenaltyPolicy` owners above |
| `PayablePenalty` | Shared by the `LibraryService`, `BorrowingRecord`, and `Reservation` owners |
| `Validation` | Shared by all Java component owners |

Each member owns at least two classes, individually or through a shared assignment.

All Java types listed here are in `src/java/`. The JDK HTTP types used by `LibraryServer` are external dependencies, not project-owned classes. The class diagram is in `diagram/LS_Class_Diagram.drawio`.
