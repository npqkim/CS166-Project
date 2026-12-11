-- Bounty Hunter - Indexing and Performance Analysis
--   lines to run below:
--   python3 generate_data.py --scale 500 --out large_data
--   createdb bounty_hunter_large
--   psql -d bounty_hunter_large -f bounty_hunter_tables.sql
--   cd large_data
--   psql -d bounty_hunter_large -f load_data.sql
--   cd ..
--   psql -d bounty_hunter_large -f index.sql
--
-- The large copy has a bit more substantial data.
\pset pager off
-- Start without our indexes, and update the table statistics so the
-- planner's row estimates are accurate for both runs
DROP INDEX IF EXISTS idx_report_hacker;
DROP INDEX IF EXISTS idx_report_submission;
ANALYZE;

-- BEFORE INDEXING
\echo 'QUERY 1 (before): specific search - reports by one hacker'
EXPLAIN ANALYZE
SELECT report_id, bounty_id, status, submission_date
FROM Report
WHERE hacker_id = 4242
ORDER BY report_id;

\echo 'QUERY 2 (before): range - reports submitted in one week'
EXPLAIN ANALYZE
SELECT report_id, hacker_id, bounty_id, status, submission_date
FROM Report
WHERE submission_date >= '2026-03-01' AND submission_date < '2026-03-08'
ORDER BY submission_date;

-- INDEXES
-- PostgreSQL makes indexes for primary keys and UNIQUE columns.
-- In order to speed up finding all reports by one hacker (query 1), this uses a hash index, which is good for equality searches.  (A B-tree would also work.)
CREATE INDEX idx_report_hacker ON Report(hacker_id);

-- In order to speed up finding reports submitted between two dates (query 2).
-- A B-tree keeps the dates in order, so a range is one continuous section of it.
CREATE INDEX idx_report_submission ON Report USING btree (submission_date);

ANALYZE;

-- AFTER INDEXING (same queries)
\echo 'QUERY 1 (after)'
EXPLAIN ANALYZE
SELECT report_id, bounty_id, status, submission_date
FROM Report
WHERE hacker_id = 4242
ORDER BY report_id;

\echo 'QUERY 2 (after)'
EXPLAIN ANALYZE
SELECT report_id, hacker_id, bounty_id, status, submission_date
FROM Report
WHERE submission_date >= '2026-03-01' AND submission_date < '2026-03-08'
ORDER BY submission_date;