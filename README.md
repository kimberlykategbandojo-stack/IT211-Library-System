# IT211 · Online Library System

Students can find, borrow, reserve and renew books. Librarians inspect returns, confirm lost books and settle penalties. This local classroom demo uses Java and CSV storage.

## Run on Windows

1. Install **JDK 21** with the option to add Java to PATH. Open a new PowerShell window and check that `java -version` and `javac -version` both work. The source targets Java 11 or later.
2. Download the [project ZIP](https://github.com/kimberlykategbandojo-stack/IT211-Library-System/archive/refs/heads/main.zip) and extract it. Open PowerShell in the folder containing `README.md` and `src`.
3. Choose a temporary staff password in the commands below. Run each line in the same window.

```powershell
javac -encoding UTF-8 -d out src/java/*.java src/test/CoreClassesTest.java
$env:OLS_STAFF_USERNAME = "librarian"
$env:OLS_STAFF_PASSWORD = "choose-a-demo-password"
java -cp out LibraryServer
```

Open the [student site](http://localhost:2350/) and register with a fictional eight-digit ID, full name and phone number. Sign in to the [staff dashboard](http://localhost:2350/staff.html) with the credentials above. Keep the terminal open. Press **Ctrl+C** to stop the server.

**Desktop, console and tests.** After compiling, run `java -cp out LibrarySwing` for the student desktop window, `java -cp out LibraryConsole` for the text menu or `java -cp out CoreClassesTest` for tests. Close the running client or server before switching. Swing uses the same CSV and needs no web server.

**Data.** The first run creates `data/library-data.csv` with sample books or imports an existing `data/library-data.txt`. Back up the CSV. Run only one instance at a time. No database or extra Java libraries are required.

## Team and class ownership

| Member | Assigned classes and interfaces |
| --- | --- |
| Kimberly Kate G. Bandojo | LibraryServer, LibraryConsole, LibraryService, BorrowingRecord, BorrowingPolicy, StandardBorrowingPolicy |
| Maricar G. Dedase | LibraryConsole, LibraryService, DigitalReceipt, LibraryStorage, FileStorage, CsvSnapshot, BorrowingPolicy, StandardBorrowingPolicy |
| Charles Angelo E. Golde | Student, Reservation, DigitalReceipt |
| Ruth G. Bonayon | Student, Book, BorrowingRecord |
| Ana Maria Noreen E. Goyal | Reservation, LibraryStorage, FileStorage, CsvSnapshot |
| Andrei V. Lotivio | LibraryServer, Book, CoreClassesTest (including WeekdayPickupPolicy and MemoryStorage) |

**Shared assignments** follow the [class ownership record](docs/class-ownership.md).

- **All six** share Validation. **Bandojo and Lotivio** share the LibraryServer helpers ApiHandler, StaticHandler, JsonUtil and JsonUtil.ValueWriter.
- **All except Dedase** share LibraryEntity, Book.Status, BorrowingRecord.Status and Reservation.Status.
- **All except Lotivio** share PenaltyPolicy, StandardPenaltyPolicy, PayablePenalty, DamageAssessment, NoDamageAssessment, MinorDamageAssessment, ModerateDamageAssessment and SevereDamageAssessment.
- **Bandojo, Dedase, Golde and Goyal** share ReservationPolicy and StandardReservationPolicy.
- **Bandojo, Dedase, Golde and Bonayon** share RegistrationPolicy and StandardRegistrationPolicy.

[Proposal](docs/proposal.md) · [CRC cards](docs/1.05-CRC-Cards.md) · [Class diagram](diagram/LS_Class_Diagram.drawio) · [Use cases](diagram/LS_Use_Case.drawio) · [Sequence](diagram/LS_Sequence_Diagram.drawio) · [Flowchart](diagram/LS_Flowchart.drawio)
