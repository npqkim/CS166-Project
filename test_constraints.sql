-- Bounty Hunter: integrity tests
-- Run after load_data.sql:  psql -d <dbname> -f test_constraints.sql
-- Everything runs inside a transaction that is rolled back, so the data is unchanged.

BEGIN;

-- Runs a statement that SHOULD be rejected. PASS = the database refused it.
CREATE FUNCTION pg_temp.expect_fail(label TEXT, stmt TEXT) RETURNS TEXT AS $$
BEGIN
    EXECUTE stmt;
    RETURN 'FAIL  ' || label || '  (was accepted)';
EXCEPTION WHEN OTHERS THEN
    RETURN 'PASS  ' || label || '  -> ' || SQLERRM;
END;
$$ LANGUAGE plpgsql;

-- Runs a statement that SHOULD succeed. PASS = the database accepted it.
CREATE FUNCTION pg_temp.expect_ok(label TEXT, stmt TEXT) RETURNS TEXT AS $$
BEGIN
    EXECUTE stmt;
    RETURN 'PASS  ' || label;
EXCEPTION WHEN OTHERS THEN
    RETURN 'FAIL  ' || label || '  -> ' || SQLERRM;
END;
$$ LANGUAGE plpgsql;


\echo '=== Part 1: declarative constraints (each bad row must be rejected) ==='
SELECT result FROM (VALUES
 (1,  pg_temp.expect_fail('Company: duplicate company_name (UNIQUE)',
      $q$INSERT INTO Company VALUES (999900, (SELECT company_name FROM Company LIMIT 1), 'new@x.example.com', 'Tech', TRUE)$q$)),
 (2,  pg_temp.expect_fail('Company: malformed contact_email (CHECK)',
      $q$INSERT INTO Company VALUES (999901, 'Bad Email Co', 'not-an-email', 'Tech', TRUE)$q$)),
 (3,  pg_temp.expect_fail('Company: missing company_name (NOT NULL)',
      $q$INSERT INTO Company VALUES (999902, NULL, 'a@b.example.com', 'Tech', TRUE)$q$)),
 (4,  pg_temp.expect_fail('Hacker: duplicate username (UNIQUE)',
      $q$INSERT INTO Hacker (hacker_id, username, email) VALUES (999900, (SELECT username FROM Hacker LIMIT 1), 'dup@example.org')$q$)),
 (5,  pg_temp.expect_fail('Hacker: negative reputation_score (CHECK)',
      $q$INSERT INTO Hacker (hacker_id, username, email, reputation_score) VALUES (999901, 'neg_rep', 'neg@example.org', -5)$q$)),
 (6,  pg_temp.expect_fail('Hacker: duplicate hacker_id (PRIMARY KEY)',
      $q$INSERT INTO Hacker (hacker_id, username, email) VALUES (1, 'pk_clash', 'pk@example.org')$q$)),
 (7,  pg_temp.expect_fail('VulnerabilityCategory: invalid severity (CHECK)',
      $q$INSERT INTO VulnerabilityCategory VALUES (999900, 'Made Up', NULL, 'Extreme')$q$)),
 (8,  pg_temp.expect_fail('Bounty: reward_amount of 0 (CHECK)',
      $q$INSERT INTO Bounty VALUES (999900, 1, 1, 'Zero reward', 'https://x.example.com', 0, 'Active', NULL)$q$)),
 (9,  pg_temp.expect_fail('Bounty: target_url without http(s) (CHECK)',
      $q$INSERT INTO Bounty VALUES (999901, 1, 1, 'Bad URL', 'ftp://x.example.com', 100, 'Active', NULL)$q$)),
 (10, pg_temp.expect_fail('Bounty: invalid status (CHECK)',
      $q$INSERT INTO Bounty VALUES (999902, 1, 1, 'Bad status', 'https://x.example.com', 100, 'Open', NULL)$q$)),
 (11, pg_temp.expect_fail('Bounty: Closed without closed_by_company_id (CHECK)',
      $q$INSERT INTO Bounty VALUES (999903, 1, 1, 'Closed no closer', 'https://x.example.com', 100, 'Closed', NULL)$q$)),
 (12, pg_temp.expect_fail('Bounty: closed by a different company (CHECK)',
      $q$INSERT INTO Bounty VALUES (999904, 1, 1, 'Wrong closer', 'https://x.example.com', 100, 'Closed', 2)$q$)),
 (13, pg_temp.expect_fail('Bounty: same title twice for one company (UNIQUE)',
      $q$INSERT INTO Bounty SELECT 999905, company_id, category_id, title, target_url, reward_amount, 'Active', NULL FROM Bounty WHERE bounty_id = 1$q$)),
 (14, pg_temp.expect_fail('Bounty: company that does not exist (FOREIGN KEY)',
      $q$INSERT INTO Bounty VALUES (999906, 9999999, 1, 'Ghost company', 'https://x.example.com', 100, 'Active', NULL)$q$)),
 (15, pg_temp.expect_fail('Accepts: same hacker accepts same bounty twice (PRIMARY KEY)',
      $q$INSERT INTO Accepts SELECT hacker_id, bounty_id FROM Accepts LIMIT 1$q$)),
 (16, pg_temp.expect_fail('CollaboratesWith: hacker collaborates with self (CHECK)',
      $q$INSERT INTO CollaboratesWith VALUES (3, 3)$q$)),
 (17, pg_temp.expect_fail('CollaboratesWith: reversed duplicate pair (CHECK)',
      $q$INSERT INTO CollaboratesWith SELECT collaborator_id, hacker_id FROM CollaboratesWith LIMIT 1$q$)),
 (18, pg_temp.expect_fail('Report: on a bounty the hacker never accepted (FOREIGN KEY to Accepts)',
      $q$INSERT INTO Report (report_id, hacker_id, bounty_id, category_id, exploit_steps)
         SELECT 999900, h.hacker_id, 1, 1, 'steps' FROM Hacker h
         WHERE NOT EXISTS (SELECT 1 FROM Accepts a WHERE a.hacker_id = h.hacker_id AND a.bounty_id = 1) LIMIT 1$q$)),
 (19, pg_temp.expect_fail('Report: Resolved with no reviewer (CHECK)',
      $q$INSERT INTO Report (report_id, hacker_id, bounty_id, category_id, exploit_steps, status)
         SELECT 999901, hacker_id, bounty_id, 1, 'steps', 'Resolved' FROM Accepts LIMIT 1$q$)),
 (20, pg_temp.expect_fail('Report: blank exploit_steps (CHECK)',
      $q$INSERT INTO Report (report_id, hacker_id, bounty_id, category_id, exploit_steps)
         SELECT 999902, hacker_id, bounty_id, 1, '   ' FROM Accepts LIMIT 1$q$)),
 (21, pg_temp.expect_fail('Report: invalid status (CHECK)',
      $q$UPDATE Report SET status = 'Approved' WHERE report_id = 1$q$)),
 (22, pg_temp.expect_fail('Payout: second payout for the same report (UNIQUE)',
      $q$INSERT INTO Payout SELECT 999900, company_id, hacker_id, report_id, 10, CURRENT_DATE, 'PayPal' FROM Payout LIMIT 1$q$)),
 (23, pg_temp.expect_fail('Payout: negative amount (CHECK)',
      $q$UPDATE Payout SET amount = -100 WHERE payout_id = 1$q$)),
 (24, pg_temp.expect_fail('Payout: unsupported transaction_method (CHECK)',
      $q$UPDATE Payout SET transaction_method = 'Gift Card' WHERE payout_id = 1$q$)),
 (25, pg_temp.expect_fail('Company: delete a company that has bounties (FOREIGN KEY)',
      $q$DELETE FROM Company WHERE company_id = 1$q$)),
 (26, pg_temp.expect_fail('Hacker: delete a hacker who has reports (FOREIGN KEY)',
      $q$DELETE FROM Hacker WHERE hacker_id IN (SELECT hacker_id FROM Report LIMIT 1)$q$))
) AS t(n, result) ORDER BY n;


\echo '=== Part 2: valid actions (each must be accepted) ==='
SAVEPOINT valid_actions;
SELECT result FROM (VALUES
 (1, pg_temp.expect_ok('Insert a new verified company and an Active bounty',
     $q$INSERT INTO Company VALUES (999950, 'Test Co', 'sec@testco.example.com', 'Tech', TRUE);
        INSERT INTO Bounty VALUES (999950, 999950, 1, 'Find SQL Injection in Test API', 'https://test.example.com', 500, 'Active', NULL)$q$)),
 (2, pg_temp.expect_ok('Hacker accepts the bounty, then files a Pending report',
     $q$INSERT INTO Accepts VALUES (1, 999950);
        INSERT INTO Report (report_id, hacker_id, bounty_id, category_id, exploit_steps) VALUES (999950, 1, 999950, 1, 'steps')$q$)),
 (3, pg_temp.expect_ok('Company reviews and resolves the report, then pays it',
     $q$UPDATE Report SET status = 'Resolved', reviewed_by_company_id = 999950 WHERE report_id = 999950;
        INSERT INTO Payout VALUES (999950, 999950, 1, 999950, 500, CURRENT_DATE, 'PayPal')$q$)),
 (4, pg_temp.expect_ok('Company closes its own bounty',
     $q$UPDATE Bounty SET status = 'Closed', closed_by_company_id = 999950 WHERE bounty_id = 999950$q$)),
 (5, pg_temp.expect_ok('Deleting a hacker with no reports also removes their acceptances (CASCADE)',
     $q$INSERT INTO Hacker (hacker_id, username, email) VALUES (999951, 'temp_user', 'temp@example.org');
        INSERT INTO Accepts VALUES (999951, 999950);
        DELETE FROM Hacker WHERE hacker_id = 999951$q$))
) AS t(n, result) ORDER BY n;
ROLLBACK TO SAVEPOINT valid_actions;   -- undo Part 2 before checking the loaded data


\echo '=== Part 3: application rules not enforced by constraints (each count must be 0) ==='
SELECT check_name, violations FROM (VALUES
 (1, 'Reviewer is not the bounty''s company',
     (SELECT count(*) FROM Report r JOIN Bounty b USING (bounty_id)
      WHERE r.reviewed_by_company_id <> b.company_id)),
 (2, 'Payout for a report that is not Resolved',
     (SELECT count(*) FROM Payout p JOIN Report r USING (report_id) WHERE r.status <> 'Resolved')),
 (3, 'Payout hacker/company does not match report and bounty',
     (SELECT count(*) FROM Payout p JOIN Report r ON r.report_id = p.report_id
      JOIN Bounty b ON b.bounty_id = r.bounty_id
      WHERE p.hacker_id <> r.hacker_id OR p.company_id <> b.company_id)),
 (4, 'Payout larger than the bounty reward',
     (SELECT count(*) FROM Payout p JOIN Report r USING (report_id)
      JOIN Bounty b ON b.bounty_id = r.bounty_id WHERE p.amount > b.reward_amount)),
 (5, 'Bounty posted by an unverified company',
     (SELECT count(*) FROM Bounty b JOIN Company c USING (company_id) WHERE NOT c.verified_status)),
 (6, 'reputation_score is not 10 x Resolved reports',
     (SELECT count(*) FROM Hacker h WHERE h.reputation_score <>
      10 * (SELECT count(*) FROM Report r WHERE r.hacker_id = h.hacker_id AND r.status = 'Resolved'))),
 (7, 'Report submitted before the hacker joined',
     (SELECT count(*) FROM Report r JOIN Hacker h USING (hacker_id) WHERE r.submission_date::date < h.join_date)),
 (8, 'Payment dated before the report was submitted',
     (SELECT count(*) FROM Payout p JOIN Report r USING (report_id) WHERE p.payment_date < r.submission_date::date)),
 (9, 'Pending report on a Paused or Closed bounty',
     (SELECT count(*) FROM Report r JOIN Bounty b USING (bounty_id)
      WHERE r.status = 'Pending' AND b.status <> 'Active'))
) AS t(n, check_name, violations) ORDER BY n;

ROLLBACK;
