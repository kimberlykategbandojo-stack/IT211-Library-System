# Project Proposal: Online Library System

## 1. Project Overview

The Online Library System is a local library application with a Java HTTP server, a browser-based student site, a librarian dashboard, a Swing student window, a console interface, and a UTF-8 CSV file. Students can register, browse the catalog, borrow or reserve books, request returns, extend eligible loans, and review receipts, history, profiles, and penalties. Librarians inspect returns, review lost-book reports, and settle recorded penalties.

The application is a classroom demonstration. It is not intended for public deployment or real sensitive student records.

## 2. Problem Statement

Manual tracking of catalog copies, student borrowing, due dates, reservations, returns, and penalties can be difficult to search and keep consistent. This project provides a single local application that records these activities and applies the same transaction rules across its web, Swing and console interfaces.

## 3. Proposed Solution

The Java `LibraryServer` serves the browser interface and exposes HTTP endpoints. `LibraryService` coordinates domain objects and applies injectable borrowing, reservation, penalty, and registration policies. `FileStorage` reads and writes persistent records in `data/library-data.csv`. `LibraryConsole` and `LibrarySwing` use the same service and data file for text and desktop access.

## 4. Objectives

- Provide a searchable catalog and student account workflow.
- Support borrowing, reservation and waitlists, return inspection, extensions, receipts, history, and penalty review.
- Provide librarian actions for confirming returns, deciding lost-book reports, and settling penalties.
- Persist catalog and transaction data across server restarts.
- Demonstrate object-oriented design through domain models, policy interfaces, and focused application layers.

## 5. Intended Users

- **Students:** register, sign in, search for books, manage borrowings and reservations, and review account activity.
- **Librarians or demonstrators:** review library-wide activity and process return, lost-book, and penalty workflows.
- **Project evaluators:** review the application as a Java and web-development classroom project.

## 6. Implemented Features

- Registration with an eight-digit Student ID, full name, phone number, and agreement to the terms.
- Student sign-in and sign-out using Student ID.
- Catalog search by title, author, or category, with copy availability.
- Three-day standard loans with one two-day extension with a due date preview when eligible.
- Up to two active borrowings and two pending reservation requests per student under the standard policies.
- Holds with a seven-day pickup window and a waitlist when no copy is available. The queue skips a currently blocked student while retaining their position.
- Student return requests followed by librarian inspection and confirmation.
- Borrowing receipts, transaction history, profiles, and penalty details.
- Penalty records for overdue loans, damaged books, lost books, and expired reservations. The standard overdue rate is PHP 20 per day; standard fixed charges are supplied by `StandardPenaltyPolicy` and damage assessments.
- Librarian dashboard for inventory, reservations, pending return inspections, lost-book reports, and penalty settlement.
- Responsive student and staff web interfaces plus console and Swing student workflows.
- Local persistence in a UTF-8 CSV file with legacy TXT import.

Student borrowing and reservation limits, durations, validation, charges, and restrictions are implemented through `BorrowingPolicy`, `ReservationPolicy`, `RegistrationPolicy`, and `PenaltyPolicy`. `LibraryService` uses standard implementations by default and supports policy injection through its overloaded constructor.

The standard fixed charges are PHP 1,000 for a confirmed lost book and PHP 50 for an expired held reservation. During return inspection the librarian can record an additional penalty with a reason.

## 7. Scope and Assumptions

### In scope

- Local use at `http://localhost:2350`.
- Student-facing web, console and Swing workflows.
- A librarian dashboard for operational decisions in the demonstration.
- A sample catalog, transaction rules, and local persistence.

### Out of scope

- Public internet or cloud deployment.
- Password-based student authentication or production-grade identity management.
- Real payment processing, email notifications, or barcode scanning.
- Multi-user coordination across multiple server processes or shared databases.

### Assumptions and limitations

- JDK 11 or newer and a modern browser are available.
- The server is run from the project folder so it can locate its web files and data.
- Student sign-in uses an eight-digit ID without a password. Staff credentials are provided via environment variables. Neither authentication flow is intended for production use.
- Web student and librarian sessions are held in memory and end when the server stops.
- Run only one of the web server, console or Swing desktop client at a time against the same data file.
- The application records settlement decisions but does not move money.

## 8. Object-Oriented Design

| Type | Responsibility |
|---|---|
| `LibraryServer` | Starts the HTTP server, routes student and staff requests, and serves static files. |
| `LibraryConsole` | Presents the console workflow and delegates operations to the service. |
| `LibrarySwing` | Presents student actions in a desktop window and displays service errors in dialogs. |
| `LibraryService` | Owns application state and coordinates workflows and policies. |
| `FileStorage` | Implements `LibraryStorage` and uses `CsvSnapshot` to load and save CSV records. |
| `LibraryEntity` | Shared base type for persistent domain records. |
| `Student`, `Book` | Student profile and catalog copy state. |
| `BorrowingRecord`, `Reservation`, `DigitalReceipt` | Borrowing lifecycle, reservation/waitlist lifecycle, and receipt data. |
| `BorrowingPolicy`, `ReservationPolicy`, `PenaltyPolicy`, `RegistrationPolicy` | Interfaces for configurable rules, with standard implementations. |
| `DamageAssessment` and its implementations | Supplies the charge for each book condition during return inspection. |
| `PayablePenalty`, `Validation` | Shared settlement and validation helpers. |

The server separates HTTP concerns from business rules. The service works with domain records and policies, and delegates persistence through `LibraryStorage`. See the [CRC cards](1.05-CRC-Cards.md), [class ownership](class-ownership.md), and [class diagram](../diagram/LS_Class_Diagram.drawio).

## 9. Main Workflows

1. A student opens the site, registers if needed, and signs in using their Student ID.
2. The student browses the catalog and requests an available copy or joins a reservation queue.
3. `LibraryService` checks the configured policies, updates records and inventory, creates a receipt when a borrowing begins, and persists the change.
4. The student views current borrowings, reservations, receipts, history, profile, or penalties, and may extend an eligible loan or request a return.
5. A librarian reviews a requested return and confirms its condition, or reviews a lost-book report. The service records applicable charges and inventory changes.
6. A librarian confirms penalty settlements. This records settlement in the application only.

## 10. Non-Functional Requirements

- **Usability:** provide readable pages, clear navigation, and transaction feedback.
- **Compatibility:** support modern desktop and mobile browsers.
- **Reliability:** validate requests and apply service rules before saving changes.
- **Maintainability:** keep server, service, models, policies, storage, and frontend in separate files.
- **Persistence:** preserve saved records across restarts using the local data file.
- **Security limits:** local demonstration only; Student ID sign-in and environment-configured staff credentials do not constitute production identity security.

## 11. Success Measures

- Java sources compile with JDK 11 or newer.
- The server starts and serves the student site and staff dashboard on port 2350.
- Students can register, sign in, browse, borrow, reserve, return-request, and review account activity.
- Librarians can review records and confirm the available staff workflows.
- Policy rules are applied and persisted data remains available after restart.
- The console offers student workflows through the same service layer.

## 12. Risks and Mitigations

| Risk | Mitigation |
|---|---|
| Port 2350 is already in use. | Stop the other local server or change the configured port and documentation together. |
| The server cannot locate web or data files. | Start it from the project root and preserve the documented folder layout. |
| The data file is edited or removed accidentally. | Back up `data/library-data.csv` before manual changes. |
| A local record is treated as protected personal data. | Use sample records and restrict the demonstration to local use. |
| The server stops or the computer shuts down. | Restart the server; saved data remains in the data file. |
| Authentication is mistaken for production security. | Keep the application local and avoid using sensitive records. |

## 13. Conclusion

The Online Library System demonstrates catalog and transaction workflows through Java, browser and console interfaces, policy-based rules, and local persistence. Its student and librarian features are suitable for classroom demonstration, with authentication, deployment, and payment limitations kept explicit.
