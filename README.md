# Bounty Hunter - Phase 3

Bounty Hunter is a bug bounty portal. Companies post bounties, hackers accept them and submit reports, and companies review the reports and pay the hackers. The app is written in Java Swing and stores everything in a PostgreSQL database through JDBC.

## 1. What you need to install

- **Java JDK 17 or newer**
  - If you don't have it, download Temurin 21 from [adoptium.net](https://adoptium.net) and run the installer.
- **PostgreSQL**
  - **Mac:** [Postgres.app](https://postgresapp.com). Open it and click Initialize / Start. Then add its tools to your PATH so `psql` works in the terminal:
    ```bash
    sudo mkdir -p /etc/paths.d && echo /Applications/Postgres.app/Contents/Versions/latest/bin | sudo tee /etc/paths.d/postgresapp
    ```
    Close the terminal and open a new one, then check with `psql --version`.
  - **Windows:** the installer from [postgresql.org](https://www.postgresql.org/download/). Remember the password you set for the `postgres` user, you need it later.
- **VS Code or Regular Terminal**  (optional, we used its terminal to run everything)
- **Python 3** (only needed for the indexing part, to make the large test data)

## 2. Getting the code

Clone the repo and go into the project folder:

```bash
git clone https://github.com/npqkim/CS166-Project.git
cd CS166-Project
```

## 3. Setting up the database (only once)

Make sure PostgreSQL is running. Open a terminal in this folder and run:

```bash
createdb bounty_hunter
psql -d bounty_hunter -f bounty_hunter_tables.sql
psql -d bounty_hunter -f load_data.sql
psql -d bounty_hunter -f test_constraints.sql
```

- `bounty_hunter_tables.sql` creates the 8 tables (same schema as Phase 1)
- `load_data.sql` loads the sample data from the `.txt` files
- `test_constraints.sql` checks the constraints work. Every line should say PASS or 0. It doesn't change any data.

On Windows, add `-U postgres` to each command (for example `psql -U postgres -d bounty_hunter -f load_data.sql`) and type the postgres password when it asks.

## 4. Connection settings

The connection settings are at the top of `BountyHunterApp.java`:

```java
private static final String URL = "jdbc:postgresql://localhost:5432/bounty_hunter";
private static final String USER = "postgres";
private static final String PASSWORD = "";
```

- Postgres.app on Mac doesn't need a password, so leave `PASSWORD` empty.
- On Windows, put the password you chose when installing PostgreSQL.
- If your database has a different name or port, change `URL`.

## 5. Running the app

PostgreSQL has to be running first. Then, from this folder:

```bash
javac -cp postgresql-42.7.2.jar BountyHunterApp.java
java -cp .:postgresql-42.7.2.jar BountyHunterApp          # Mac / Linux
java -cp ".;postgresql-42.7.2.jar" BountyHunterApp        # Windows
```


## 6. Using the app

There is one tab for each main table, plus a Queries tab. Every tab works the same way:

- Type in the search box and press **Search** (or Enter). Leave it empty to see everything.
- **Add** opens a small form to make a new record.
- Select a row first, then **Edit**, **Delete** or one of the buttons.

| Tab | What you can do |
|---|---|
| Companies | add, edit, delete, "Show company's bounties" |
| Hackers | add, edit, delete, "Accept a bounty", "Show hacker's reports" |
| Bounties | post, edit, delete, "Show bounty's reports" |
| Reports | submit, review (change status), delete, "Show report details" |
| Payouts | pay a resolved report, edit, delete |
| Queries | pick a query from the list and press Run |

A normal walk-through of the whole process:

1. **Companies tab:** Add a company and check "Verified".
2. **Bounties tab:** Post a bounty for that company.
3. **Hackers tab:** Add a hacker, select them and click "Accept a bounty".
4. **Reports tab:** Submit a report for that hacker and bounty (it starts as Pending).
5. **Reports tab:** Select the report, click Review and set it to Resolved. The hacker's reputation goes up by 10.
6. **Payouts tab:** Click "Pay a resolved report" and pick that report.

Everything you do is saved in the database locally here.

The app checks your input before saving (required fields, email and URL format, money amounts) and shows a message if something is wrong. If the database blocks something, the app explains why. For example, deleting a hacker who has reports is blocked by a foreign key, and submitting a report for a bounty the hacker never accepted is blocked too.

Rules the app also checks:

- only verified companies can post bounties
- reports can only be submitted to Active bounties
- the reviewer of a report is the bounty's company
- only Resolved reports can be paid, and a payout can't be more than the reward
- a paid report has to stay Resolved
- a bounty can't be paused or closed while it has Pending reports
- reputation_score = 10 x the hacker's Resolved reports (updated automatically)

## 7. Going back to the original data

To undo everything we changed to go to the sample data:

```bash
psql -d bounty_hunter -f bounty_hunter_tables.sql
psql -d bounty_hunter -f load_data.sql
```

## 8. Queries (`queries.sql` and the Queries tab)

| # | Query | Type |
|---|---|---|
| 1 | Payout history | join |
| 2 | Total and average payout per company | aggregate |
| 3 | Bounties that pay more than the average reward | subquery |
| 4 | Hackers who reported on every bounty they accepted | condition across all related records |
| 5 | Top 5 hackers by money earned | ranking |
| 6 | Resolved reports that haven't been paid yet | our choice |


## 9. Indexing (`index.sql`)

The sample data is too small for indexes to matter, so `index.sql` runs on a bigger copy of the data in a separate database. It doesn't interact with the app.

```bash
python3 generate_data.py --scale 500 --out large_data
createdb bounty_hunter_large
psql -d bounty_hunter_large -f bounty_hunter_tables.sql
cd large_data
psql -d bounty_hunter_large -f load_data.sql
cd ..
psql -d bounty_hunter_large -f index.sql
```

It runs two queries with `EXPLAIN ANALYZE`, creates the indexes, then runs them again so the plans and times can be compared.

## 910. Files

| File | What it is |
|---|---|
| `BountyHunterApp.java` | the whole app (Java Swing + JDBC) |
| `postgresql-42.7.2.jar` | PostgreSQL JDBC driver |
| `bounty_hunter_tables.sql` | creates the tables |
| `load_data.sql` | loads the `.txt` files into the tables |
| `test_constraints.sql` | tests the constraints (changes nothing) |
| `queries.sql` | the 6 queries |
| `index.sql` | indexing and `EXPLAIN ANALYZE` (Part E) |
| `generate_data.py` | the script that made the `.txt` files |
| `*.txt` | sample data, one file per table (empty field = NULL) |

