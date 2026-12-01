"""
Library Management System CSV loader.
Install once:
    pip install mysql-connector-python

Run:
    python load_csv.py
"""

import csv
import getpass
import os

import mysql.connector

DB_NAME = "Library_Management_System"
CSV_DIR = os.path.dirname(os.path.abspath(__file__))

# Configure the host and username here if needed.
MYSQL_HOST = "localhost"
MYSQL_USER = "root"
MYSQL_PASSWORD = os.environ.get("MYSQL_PASSWORD")
if MYSQL_PASSWORD is None:
    MYSQL_PASSWORD = getpass.getpass("MySQL password (press Enter if none): ")

FILES = [
    ("SECTION.csv", "SECTION"),
    ("BOOK_TYPE.csv", "BOOK_TYPE"),
    ("MEMBER_CATEGORY.csv", "MEMBER_CATEGORY"),
    ("CATEGORY_BOOK_LIMIT.csv", "CATEGORY_BOOK_LIMIT"),
    ("BOOK.csv", "BOOK"),
    ("AUTHOR.csv", "AUTHOR"),
    ("BOOK_AUTHOR.csv", "BOOK_AUTHOR"),
    ("COPY.csv", "COPY"),
    ("MEMBER.csv", "MEMBER"),
    ("MEMBER_PHONE.csv", "MEMBER_PHONE"),
    ("MEMBER_EMAIL.csv", "MEMBER_EMAIL"),
    ("STUDENT.csv", "STUDENT"),
    ("LIBRARY_STAFF.csv", "LIBRARY_STAFF"),
    ("STAFF_PHONE.csv", "STAFF_PHONE"),
    ("STAFF_EMAIL.csv", "STAFF_EMAIL"),
    ("VENDOR.csv", "VENDOR"),
    ("VENDOR_PHONE.csv", "VENDOR_PHONE"),
    ("VENDOR_EMAIL.csv", "VENDOR_EMAIL"),
    ("ACQUISITION.csv", "ACQUISITION"),
    ("ISSUE_RECORD.csv", "ISSUE_RECORD"),
    ("FINE.csv", "FINE"),
    ("RESERVATION.csv", "RESERVATION"),
]

cnx = mysql.connector.connect(
    host=MYSQL_HOST,
    user=MYSQL_USER,
    password=MYSQL_PASSWORD,
    database=DB_NAME,
)
cur = cnx.cursor()

for filename, table in FILES:
    path = os.path.join(CSV_DIR, filename)
    with open(path, newline="", encoding="utf-8-sig") as csv_file:
        reader = csv.reader(csv_file)
        columns = next(reader)
        placeholders = ",".join(["%s"] * len(columns))
        col_sql = ",".join(f"`{column}`" for column in columns)
        sql = f"INSERT INTO `{table}` ({col_sql}) VALUES ({placeholders})"
        rows = [
            tuple(value if value != "" else None for value in row)
            for row in reader
        ]

    cur.executemany(sql, rows)
    cnx.commit()
    print(f"{table}: loaded {len(rows)} rows")

cur.close()
cnx.close()
print("\nCSV loading completed successfully.")
print("Next: run 02_reconcile_seed.sql, then 03_create_triggers.sql")
