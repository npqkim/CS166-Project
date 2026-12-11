-- Bounty Hunter: Phase 3 queries
-- These are the same 6 queries the app runs from the Queries tab.
-- Run:  psql -d bounty_hunter -f queries.sql

-- 1. Join: payout history showing who was paid, by which company, for which bounty
SELECT p.payout_id, h.username, c.company_name, b.title, p.amount, p.payment_date
FROM Payout p
JOIN Hacker h ON p.hacker_id = h.hacker_id
JOIN Company c ON p.company_id = c.company_id
JOIN Report r ON p.report_id = r.report_id
JOIN Bounty b ON r.bounty_id = b.bounty_id
ORDER BY p.payment_date DESC;

-- 2. Aggregate: number of payouts, total paid and average payout for each company
SELECT c.company_name, COUNT(*) AS num_payouts, SUM(p.amount) AS total_paid, ROUND(AVG(p.amount), 2) AS avg_payout
FROM Company c
JOIN Payout p ON c.company_id = p.company_id
GROUP BY c.company_name
ORDER BY total_paid DESC;

-- 3. Subquery: bounties that pay more than the average bounty reward
SELECT title, reward_amount
FROM Bounty
WHERE reward_amount > (SELECT AVG(reward_amount) FROM Bounty)
ORDER BY reward_amount DESC;

-- 4. Condition across all related records: hackers who submitted a report
--    on every bounty they accepted
SELECT h.username
FROM Hacker h
JOIN Accepts a ON h.hacker_id = a.hacker_id
GROUP BY h.hacker_id, h.username
HAVING COUNT(*) = (SELECT COUNT(DISTINCT r.bounty_id) FROM Report r WHERE r.hacker_id = h.hacker_id);

-- 5. Ranking: top 5 hackers by total money earned
SELECT h.username, SUM(p.amount) AS total_earned
FROM Hacker h
JOIN Payout p ON h.hacker_id = p.hacker_id
GROUP BY h.username
ORDER BY total_earned DESC
LIMIT 5;

-- 6. Our choice: Resolved reports that haven't been paid yet
SELECT r.report_id, h.username, b.title, b.reward_amount
FROM Report r
JOIN Hacker h ON r.hacker_id = h.hacker_id
JOIN Bounty b ON r.bounty_id = b.bounty_id
WHERE r.status = 'Resolved'
AND r.report_id NOT IN (SELECT report_id FROM Payout);
