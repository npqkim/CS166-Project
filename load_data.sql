-- Loads the .txt files into the Bounty Hunter tables.
-- Run from inside this folder, after bounty_hunter_tables.sql has been loaded:
--   psql -d <dbname> -f load_data.sql

BEGIN;
\copy VulnerabilityCategory (category_id, name, description, base_severity_level) FROM 'vulnerabilitycategory.txt' WITH (FORMAT csv, HEADER true)
\copy Company (company_id, company_name, contact_email, industry, verified_status) FROM 'company.txt' WITH (FORMAT csv, HEADER true)
\copy Hacker (hacker_id, username, email, reputation_score, join_date) FROM 'hacker.txt' WITH (FORMAT csv, HEADER true)
\copy Bounty (bounty_id, company_id, category_id, title, target_url, reward_amount, status, closed_by_company_id) FROM 'bounty.txt' WITH (FORMAT csv, HEADER true)
\copy Accepts (hacker_id, bounty_id) FROM 'accepts.txt' WITH (FORMAT csv, HEADER true)
\copy CollaboratesWith (hacker_id, collaborator_id) FROM 'collaborateswith.txt' WITH (FORMAT csv, HEADER true)
\copy Report (report_id, hacker_id, bounty_id, category_id, reviewed_by_company_id, exploit_steps, status, submission_date) FROM 'report.txt' WITH (FORMAT csv, HEADER true)
\copy Payout (payout_id, company_id, hacker_id, report_id, amount, payment_date, transaction_method) FROM 'payout.txt' WITH (FORMAT csv, HEADER true)
COMMIT;
