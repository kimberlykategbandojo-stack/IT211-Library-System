# Online Library System

A locally hosted library application with a Java HTTP server, browser interface, interactive console, and UTF-8 CSV storage. Students can register, browse books, borrow and reserve copies, request returns, extend eligible loans, and review receipts, history, profiles, and penalties. A librarian dashboard supports return inspections, lost-book decisions, and penalty settlement.

This is a classroom demonstration. Student sign-in uses an eight-digit Student ID without a password, and librarian credentials are configured through environment variables. Do not use real sensitive records or expose the server to the public internet.

## Requirements

- JDK 11 or newer
- A modern web browser for the website
- PowerShell, Command Prompt, or a terminal

The Java application uses JDK libraries and has no external Java dependencies or database server requirement.

## Compile

Run these commands from the project root, where `README.md` is located:

```powershell
New-Item -ItemType Directory -Force out
javac -d out src\java\*.java
```

## Run the website

```powershell
java -cp out LibraryServer
```

Open <http://localhost:2350>. Keep the terminal open while using the site. Press **Ctrl+C** to stop the server.

## Run the console application

Compile as above, then run:

```powershell
java -cp out LibraryConsole
```

The console uses the same `LibraryService` workflows and `data/library-data.csv` file as the web server. Do not run both against the same data file at the same time.

## Librarian dashboard

Set the account credentials in the same terminal before starting the server:

```powershell
$env:OLS_STAFF_USERNAME = "librarian"
$env:OLS_STAFF_PASSWORD = "choose-a-demo-password"
java -cp out LibraryServer
```

Open <http://localhost:2350/staff.html>. The dashboard provides library-wide transaction and inventory information and lets the librarian confirm return inspections, review lost-book reports, and settle penalties. The staff endpoints require a librarian session. Students submit return requests; a copy remains unavailable until the librarian confirms the inspection.

## Core class checks

To compile and run the included core checks:

```powershell
javac -d out src\java\*.java src\test\CoreClassesTest.java
java -cp out CoreClassesTest
```

## Main rules and features

- Search the catalog by title, author, or category.
- Standard loans last three days and may be extended once by two days.
- A student may have up to two active borrowings and two pending reservation requests. Each active borrowing or held copy uses one physical copy.
- When no copy is available, a student may join a waitlist. The earliest eligible request receives the next released copy; a blocked student keeps their place and is skipped until eligible.
- A held reservation has a seven-day pickup window. Waiting requests can be canceled without a penalty. The waitlist closes when the last copy is lost.
- Returns require librarian inspection. Overdue, damage, lost-book, and expired-reservation penalties are recorded and may restrict borrowing or reservations.
- Standard charges are PHP 20 per overdue day, PHP 1,000 for a confirmed lost book, and PHP 50 for an expired held reservation. A librarian may also record an explained additional penalty during return inspection.
- Penalty settlement is simulated in the application; no real payment is processed.
- Web student and librarian sessions are held in memory and end when the server stops.

The standard rules are implemented through `BorrowingPolicy`, `ReservationPolicy`, `PenaltyPolicy`, and `RegistrationPolicy`, with standard implementations supplied by `LibraryService`. Damage fees are represented by `DamageAssessment` implementations selected when a librarian confirms a return.

| Return condition | Assessment | Standard charge |
| --- | --- | ---: |
| None | `NoDamageAssessment` | PHP 0 |
| Minor | `MinorDamageAssessment` | PHP 50 |
| Moderate | `ModerateDamageAssessment` | PHP 150 |
| Severe | `SevereDamageAssessment` | PHP 300 |

## Data

Both entry points load `data/library-data.csv` on startup and save changes automatically. Run from the same project folder each time. Keep a backup and run only one instance. Do not commit personal records.

- **First run.** If neither data file exists, the program announces that it will create the sample catalog.
- **Migration.** If the CSV is missing and `data/library-data.txt` exists, the program imports the old records and leaves the TXT file unchanged. After migration, archive the TXT file outside the data folder to avoid reimporting an old snapshot if the CSV is deleted.
- **Recovery.** A malformed CSV stops startup with a message in the terminal. Keep a copy of the damaged file and restore a known good CSV before restarting. The program never falls back to TXT when a CSV is present.
- **Format.** Each UTF-8 row has a type and 28 positional fields, with empty padding for shorter records. Rows store students, books, loans (including penalties), reservations in queue order, receipts and a final counter record. Embedded commas, quotes and line breaks are supported. Each save writes a temporary file and atomically replaces the previous snapshot.

## Loan extensions and waitlists

My Borrowed Books shows the proposed due date on the Extend button. The service rechecks eligibility when the student clicks. An expired extension window shows a reason. `BorrowingPolicy` supplies the same decision and date for the preview and transaction. `ReservationPolicy` controls waitlist promotion, so a blocked reader keeps their position while the next eligible reader can receive a released copy.

## Project documentation and files

- `docs/proposal.md`: project scope, features, design, workflows, and limitations
- `docs/1.05-CRC-Cards.md`: CRC cards for the implemented Java classes and interfaces
- `docs/class-ownership.md`: team ownership of the Java classes and interfaces
- [Class diagram](diagram/LS_Class_Diagram.drawio)
- `diagram/LS_Flowchart.drawio`: workflow diagram
- [Borrowing and return sequence](diagram/LS_Sequence_Diagram.drawio)
- [Student and librarian use cases](diagram/LS_Use_Case.drawio)
- `src/java/`: Java server, console, service, models, policies, and helpers
- `src/web/`: student website and librarian dashboard
- `data/library-data.csv`: local persistent data
- `out/`: compiled Java output
