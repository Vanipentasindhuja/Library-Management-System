LIBRARY MANAGEMENT SYSTEM — LARGE CSV DATASET
================================================

WHAT IS INCLUDED
----------------
This package is designed for your current MySQL library schema.

CSV files:
 - SECTION.csv
 - BOOK_TYPE.csv
 - MEMBER_CATEGORY.csv
 - CATEGORY_BOOK_LIMIT.csv
 - BOOK.csv
 - AUTHOR.csv
 - BOOK_AUTHOR.csv
 - COPY.csv
 - MEMBER.csv
 - MEMBER_PHONE.csv
 - MEMBER_EMAIL.csv
 - STUDENT.csv
 - LIBRARY_STAFF.csv
 - STAFF_PHONE.csv
 - STAFF_EMAIL.csv
 - VENDOR.csv
 - VENDOR_PHONE.csv
 - VENDOR_EMAIL.csv
 - ACQUISITION.csv
 - ISSUE_RECORD.csv
 - FINE.csv
 - RESERVATION.csv

SQL / loader files:
 - 01_create_schema.sql
 - 02_reconcile_seed.sql
 - 03_create_triggers.sql
 - 04_demo_queries.sql
 - load_csv.py

DATA SIZE
---------
Books: 161
Authors: 200
Copies: 477
Members: 500
Students: 350
Staff: 6
Vendors: 8
Acquisitions: 161
Issue records: 4572
Fines: 2508
Reservations: 48

IMPORTANT DATA NOTE
-------------------
The book titles/authors are real published books and the catalog was curated
from real-world bibliographic knowledge. The operational library data
(members, phone numbers, emails, circulation history, fines, reservations,
staff contacts and vendor contacts) is SYNTHETIC DEMO DATA. It is intentionally
not real people's personal data.

LOAD ORDER
----------
1. Open MySQL Workbench.
2. Open 01_create_schema.sql and execute the whole file.
3. Do NOT execute your old 1389-line data+trigger script for this dataset.
4. Install the loader dependency:
       pip install -r requirements.txt
5. Open load_csv.py.
6. Run it and enter your MySQL password when prompted. Alternatively, set the
   MYSQL_PASSWORD environment variable before running the script.
7. Run:
       python load_csv.py
8. Open 02_reconcile_seed.sql and execute it.
9. Open 03_create_triggers.sql and execute it.
10. Open 04_demo_queries.sql and execute the demo queries.

WHY TRIGGERS ARE CREATED LAST
-----------------------------
The CSV issue history contains thousands of historical transactions. Loading
historical transactions through today's validation trigger would incorrectly
treat every historical row as a new live circulation event. Therefore the
seed data is loaded first, COPY status is reconciled, and then the triggers
are installed. From that point onward, all new issues/returns/reservations
are governed by the triggers.

FINE RATE
---------
The documented fine rate is ₹1 per late day. Both dataset trigger scripts
apply this rate.
For a copy declared lost, the confirmed charge is the catalog book price plus
10% of the late fine accrued by the loss date.

MYSQL WORKBENCH ALTERNATIVE
----------------------------
You do not have to use the Python loader. You can import each CSV through:
Server/Data Import -> Table Data Import Wizard (wording can vary by Workbench
version). Import in the same dependency order used by load_csv.py.

RECOMMENDED CHECKS AFTER LOADING
--------------------------------
SELECT COUNT(*) FROM BOOK;
SELECT COUNT(*) FROM COPY;
SELECT COUNT(*) FROM MEMBER;
SELECT COUNT(*) FROM ISSUE_RECORD;
SELECT COUNT(*) FROM FINE;
SELECT COUNT(*) FROM RESERVATION;
SHOW TRIGGERS;

Then run 04_demo_queries.sql.

SOURCE NOTE
-----------
Open Library provides public book/author APIs and bulk catalog data. A public
library dataset repository used for cross-checking the type of bibliographic
fields contains a 15,229-book library inventory with title, author, tag,
series and ISBN fields. For this demo package, only the bibliographic concept
was used; the package itself contains the curated book list above and
synthetic circulation/member data.
