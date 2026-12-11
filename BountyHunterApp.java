import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.sql.*;

/*
 * Bounty Hunter: Java Swing + JDBC + PostgreSQL.
 * Tables (see bounty_hunter_tables.sql):
 *   Company(company_id, company_name, contact_email, industry, verified_status)
 *   Hacker(hacker_id, username, email, reputation_score, join_date)
 *   VulnerabilityCategory(category_id, name, description, base_severity_level)
 *   Bounty(bounty_id, company_id, category_id, title, target_url, reward_amount, status, closed_by_company_id)
 *   Accepts(hacker_id, bounty_id)
 *   Report(report_id, hacker_id, bounty_id, category_id, reviewed_by_company_id, exploit_steps, status, submission_date)
 *   Payout(payout_id, company_id, hacker_id, report_id, amount, payment_date, transaction_method)
 *
 * Compile: javac -cp postgresql-42.7.2.jar BountyHunterApp.java
 * Run:     java -cp .:postgresql-42.7.2.jar BountyHunterApp
 */
public class BountyHunterApp {
    // Change these settings to match your PostgreSQL database.
    private static final String URL = "jdbc:postgresql://localhost:5432/bounty_hunter";
    private static final String USER = "postgres";
    private static final String PASSWORD = "";

    private Connection db;
    private JFrame frame;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new BountyHunterApp().start());
    }

    private void start() {
        try {
            db = DriverManager.getConnection(URL, USER, PASSWORD);
        } catch (SQLException e) {
            JOptionPane.showMessageDialog(null,
                "Could not connect to PostgreSQL:\n" + e.getMessage()
                + "\n\nCheck the connection settings at the top of BountyHunterApp.java.",
                "Connection error", JOptionPane.ERROR_MESSAGE);
            System.exit(1);
        }
        frame = new JFrame("Bounty Hunter");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(1000, 600);
        frame.setLocationRelativeTo(null);
        frame.setLayout(new BorderLayout(8, 8));

        JLabel title = new JLabel("Bounty Hunter - Bug Bounty Portal");
        title.setFont(new Font("SansSerif", Font.BOLD, 24));
        title.setBorder(BorderFactory.createEmptyBorder(12, 14, 4, 14));
        frame.add(title, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Companies", companiesTab());
        tabs.addTab("Hackers", hackersTab());
        tabs.addTab("Bounties", bountiesTab());
        tabs.addTab("Reports", reportsTab());
        tabs.addTab("Payouts", payoutsTab());
        tabs.addTab("Queries", queriesTab());
        frame.add(tabs, BorderLayout.CENTER);

        JLabel status = new JLabel("Connected to " + URL);
        status.setBorder(BorderFactory.createEmptyBorder(4, 14, 10, 14));
        frame.add(status, BorderLayout.SOUTH);
        frame.setVisible(true);
    }

    // COMPANIES

    private JPanel companiesTab() {
        JPanel p = basePanel();
        JTextField search = new JTextField();
        JButton find = new JButton("Search");
        JTable results = table();
        Runnable runSearch = () -> query(results,
            "SELECT company_id, company_name, contact_email, industry, verified_status FROM Company " +
            "WHERE LOWER(company_name) LIKE LOWER(?) ORDER BY company_id",
            "%" + search.getText().trim() + "%", "ID", "Company", "Email", "Industry", "Verified");
        find.addActionListener(e -> runSearch.run());
        search.addActionListener(e -> runSearch.run());

        JButton add = new JButton("Add");
        JButton edit = new JButton("Edit");
        JButton delete = new JButton("Delete");
        JButton bounties = new JButton("Show company's bounties");
        add.addActionListener(e -> { companyForm(null); runSearch.run(); });
        edit.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) { companyForm(id); runSearch.run(); }
        });
        delete.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) { delete("company", "DELETE FROM Company WHERE company_id=?", id); runSearch.run(); }
        });
        bounties.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) showRelated("Bounties posted by company " + id,
                "SELECT b.bounty_id, b.title, v.name, b.reward_amount, b.status FROM Bounty b " +
                "JOIN VulnerabilityCategory v ON v.category_id=b.category_id WHERE b.company_id=? ORDER BY b.bounty_id",
                id, "ID", "Title", "Category", "Reward", "Status");
        });

        p.add(searchBar("Company name:", search, find), BorderLayout.NORTH);
        p.add(new JScrollPane(results), BorderLayout.CENTER);
        p.add(buttons(add, edit, delete, bounties), BorderLayout.SOUTH);
        runSearch.run();
        return p;
    }

    private void companyForm(Integer id) {
        JTextField name = new JTextField(20);
        JTextField email = new JTextField(20);
        JTextField industry = new JTextField(20);
        JCheckBox verified = new JCheckBox("Verified (allowed to post bounties)", true);
        try {
            if (id != null) {
                Object[] row = getRow("SELECT company_name, contact_email, industry, verified_status FROM Company WHERE company_id=?", id);
                name.setText(text(row[0]));
                email.setText(text(row[1]));
                industry.setText(text(row[2]));
                verified.setSelected((Boolean) row[3]);
            }
            if (!form(id == null ? "Add company" : "Edit company " + id,
                      new String[]{"Name:", "Email:", "Industry:", ""}, name, email, industry, verified)) return;

            String n = name.getText().trim();
            String em = email.getText().trim();
            String ind = industry.getText().trim();
            if (n.isEmpty()) { message("Company name is required."); return; }
            if (!isEmail(em)) { message("Please enter a valid email, like security@company.com"); return; }

            if (id == null) {
                update("INSERT INTO Company (company_id, company_name, contact_email, industry, verified_status) " +
                       "VALUES (?, ?, ?, ?, ?)", nextId("Company", "company_id"), n, em, emptyToNull(ind), verified.isSelected());
                message("Company added.");
            } else {
                // only verified companies can have bounties
                if (!verified.isSelected() && count("SELECT COUNT(*) FROM Bounty WHERE company_id=?", id) > 0) {
                    message("This company has bounties, so it has to stay verified.");
                    return;
                }
                update("UPDATE Company SET company_name=?, contact_email=?, industry=?, verified_status=? WHERE company_id=?",
                       n, em, emptyToNull(ind), verified.isSelected(), id);
                message("Company updated.");
            }
        } catch (SQLException e) { sqlError(e); }
    }

    // HACKERS

    private JPanel hackersTab() {
        JPanel p = basePanel();
        JTextField search = new JTextField();
        JButton find = new JButton("Search");
        JTable results = table();
        Runnable runSearch = () -> query(results,
            "SELECT hacker_id, username, email, reputation_score, join_date FROM Hacker " +
            "WHERE LOWER(username) LIKE LOWER(?) ORDER BY hacker_id",
            "%" + search.getText().trim() + "%", "ID", "Username", "Email", "Reputation", "Joined");
        find.addActionListener(e -> runSearch.run());
        search.addActionListener(e -> runSearch.run());

        JButton add = new JButton("Add");
        JButton edit = new JButton("Edit");
        JButton delete = new JButton("Delete");
        JButton accept = new JButton("Accept a bounty");
        JButton reports = new JButton("Show hacker's reports");
        add.addActionListener(e -> { hackerForm(null); runSearch.run(); });
        edit.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) { hackerForm(id); runSearch.run(); }
        });
        delete.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) { delete("hacker", "DELETE FROM Hacker WHERE hacker_id=?", id); runSearch.run(); }
        });
        accept.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) acceptBounty(id);
        });
        reports.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) showRelated("Reports by hacker " + id,
                "SELECT r.report_id, b.title, r.status, r.submission_date, p.amount FROM Report r " +
                "JOIN Bounty b ON b.bounty_id=r.bounty_id LEFT JOIN Payout p ON p.report_id=r.report_id " +
                "WHERE r.hacker_id=? ORDER BY r.report_id",
                id, "Report", "Bounty", "Status", "Submitted", "Paid");
        });

        p.add(searchBar("Username:", search, find), BorderLayout.NORTH);
        p.add(new JScrollPane(results), BorderLayout.CENTER);
        p.add(buttons(add, edit, delete, accept, reports), BorderLayout.SOUTH);
        runSearch.run();
        return p;
    }

    private void hackerForm(Integer id) {
        JTextField username = new JTextField(20);
        JTextField email = new JTextField(20);
        try {
            if (id != null) {
                Object[] row = getRow("SELECT username, email FROM Hacker WHERE hacker_id=?", id);
                username.setText(text(row[0]));
                email.setText(text(row[1]));
            }
            if (!form(id == null ? "Add hacker" : "Edit hacker " + id,
                      new String[]{"Username:", "Email:"}, username, email)) return;

            String u = username.getText().trim();
            String em = email.getText().trim();
            if (!u.matches("[A-Za-z0-9_]{3,64}")) { message("Username must be 3-64 letters, numbers or _ (no spaces)."); return; }
            if (!isEmail(em)) { message("Please enter a valid email, like name@example.org"); return; }

            if (id == null) {
                // reputation starts at 0 and join_date defaults to today
                update("INSERT INTO Hacker (hacker_id, username, email) VALUES (?, ?, ?)", nextId("Hacker", "hacker_id"), u, em);
                message("Hacker added.");
            } else {
                update("UPDATE Hacker SET username=?, email=? WHERE hacker_id=?", u, em, id);
                message("Hacker updated.");
            }
        } catch (SQLException e) { sqlError(e); }
    }

    private void acceptBounty(int hackerId) {
        try {
            // a hacker can only accept Active bounties
            JComboBox<String> bounty = combo("SELECT bounty_id, title FROM Bounty WHERE status='Active' ORDER BY bounty_id");
            if (!form("Hacker " + hackerId + " accepts a bounty", new String[]{"Bounty:"}, bounty)) return;
            update("INSERT INTO Accepts (hacker_id, bounty_id) VALUES (?, ?)", hackerId, idOf(bounty));
            message("Bounty accepted. The hacker can now submit reports on it.");
        } catch (SQLException e) { sqlError(e); }
    }

    // BOUNTIES

    private JPanel bountiesTab() {
        JPanel p = basePanel();
        JTextField search = new JTextField();
        JButton find = new JButton("Search");
        JTable results = table();
        Runnable runSearch = () -> query(results,
            "SELECT b.bounty_id, b.title, c.company_name, b.reward_amount, b.status FROM Bounty b " +
            "JOIN Company c ON c.company_id=b.company_id WHERE LOWER(b.title) LIKE LOWER(?) ORDER BY b.bounty_id",
            "%" + search.getText().trim() + "%", "ID", "Title", "Company", "Reward", "Status");
        find.addActionListener(e -> runSearch.run());
        search.addActionListener(e -> runSearch.run());

        JButton add = new JButton("Post bounty");
        JButton edit = new JButton("Edit");
        JButton delete = new JButton("Delete");
        JButton reports = new JButton("Show bounty's reports");
        add.addActionListener(e -> { addBounty(); runSearch.run(); });
        edit.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) { editBounty(id); runSearch.run(); }
        });
        delete.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) { delete("bounty", "DELETE FROM Bounty WHERE bounty_id=?", id); runSearch.run(); }
        });
        reports.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) showRelated("Reports on bounty " + id,
                "SELECT r.report_id, h.username, r.status, r.submission_date FROM Report r " +
                "JOIN Hacker h ON h.hacker_id=r.hacker_id WHERE r.bounty_id=? ORDER BY r.report_id",
                id, "Report", "Hacker", "Status", "Submitted");
        });

        p.add(searchBar("Bounty title:", search, find), BorderLayout.NORTH);
        p.add(new JScrollPane(results), BorderLayout.CENTER);
        p.add(buttons(add, edit, delete, reports), BorderLayout.SOUTH);
        runSearch.run();
        return p;
    }

    private void addBounty() {
        try {
            // only verified companies are listed, since only they can post bounties
            JComboBox<String> company = combo("SELECT company_id, company_name FROM Company WHERE verified_status ORDER BY company_name");
            JComboBox<String> category = combo("SELECT category_id, name FROM VulnerabilityCategory ORDER BY name");
            JTextField title = new JTextField(20);
            JTextField url = new JTextField("https://", 20);
            JTextField reward = new JTextField(20);
            if (!form("Post a bounty", new String[]{"Company:", "Category:", "Title:", "Target URL:", "Reward:"},
                      company, category, title, url, reward)) return;

            String t = title.getText().trim();
            String u = url.getText().trim();
            BigDecimal r = money(reward.getText());
            if (t.isEmpty()) { message("Title is required."); return; }
            if (!u.startsWith("http://") && !u.startsWith("https://")) { message("URL must start with http:// or https://"); return; }
            if (r == null) { message("Reward must be a number greater than 0, like 1500 or 1250.50"); return; }

            update("INSERT INTO Bounty (bounty_id, company_id, category_id, title, target_url, reward_amount, status) " +
                   "VALUES (?, ?, ?, ?, ?, ?, 'Active')", nextId("Bounty", "bounty_id"), idOf(company), idOf(category), t, u, r);
            message("Bounty posted.");
        } catch (SQLException e) { sqlError(e); }
    }

    private void editBounty(int id) {
        try {
            Object[] row = getRow("SELECT title, target_url, reward_amount, status, company_id FROM Bounty WHERE bounty_id=?", id);
            JTextField title = new JTextField(text(row[0]), 20);
            JTextField url = new JTextField(text(row[1]), 20);
            JTextField reward = new JTextField(text(row[2]), 20);
            JComboBox<String> status = new JComboBox<>(new String[]{"Active", "Paused", "Closed"});
            status.setSelectedItem(row[3]);
            if (!form("Edit bounty " + id, new String[]{"Title:", "Target URL:", "Reward:", "Status:"},
                      title, url, reward, status)) return;

            String t = title.getText().trim();
            String u = url.getText().trim();
            BigDecimal r = money(reward.getText());
            String s = (String) status.getSelectedItem();
            if (t.isEmpty()) { message("Title is required."); return; }
            if (!u.startsWith("http://") && !u.startsWith("https://")) { message("URL must start with http:// or https://"); return; }
            if (r == null) { message("Reward must be a number greater than 0, like 1500 or 1250.50"); return; }
            if (!s.equals("Active") && count("SELECT COUNT(*) FROM Report WHERE bounty_id=? AND status='Pending'", id) > 0) {
                message("This bounty still has Pending reports. Review them before pausing or closing it.");
                return;
            }
            // a Closed bounty has to record who closed it (its own company)
            Object closedBy = s.equals("Closed") ? row[4] : null;
            update("UPDATE Bounty SET title=?, target_url=?, reward_amount=?, status=?, closed_by_company_id=? WHERE bounty_id=?",
                   t, u, r, s, closedBy, id);
            message("Bounty updated.");
        } catch (SQLException e) { sqlError(e); }
    }

    // REPORTS

    private JPanel reportsTab() {
        JPanel p = basePanel();
        JTextField search = new JTextField();
        JButton find = new JButton("Search");
        JTable results = table();
        Runnable runSearch = () -> query(results,
            "SELECT r.report_id, h.username, b.title, r.status, r.submission_date FROM Report r " +
            "JOIN Hacker h ON h.hacker_id=r.hacker_id JOIN Bounty b ON b.bounty_id=r.bounty_id " +
            "WHERE LOWER(h.username) LIKE LOWER(?) ORDER BY r.report_id",
            "%" + search.getText().trim() + "%", "ID", "Hacker", "Bounty", "Status", "Submitted");
        find.addActionListener(e -> runSearch.run());
        search.addActionListener(e -> runSearch.run());

        JButton add = new JButton("Submit report");
        JButton review = new JButton("Review (change status)");
        JButton delete = new JButton("Delete");
        JButton details = new JButton("Show report details");
        add.addActionListener(e -> { submitReport(); runSearch.run(); });
        review.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) { reviewReport(id); runSearch.run(); }
        });
        delete.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) { deleteReport(id); runSearch.run(); }
        });
        details.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) reportDetails(id);
        });

        p.add(searchBar("Hacker username:", search, find), BorderLayout.NORTH);
        p.add(new JScrollPane(results), BorderLayout.CENTER);
        p.add(buttons(add, review, delete, details), BorderLayout.SOUTH);
        runSearch.run();
        return p;
    }

    private void submitReport() {
        try {
            JComboBox<String> hacker = combo("SELECT hacker_id, username FROM Hacker ORDER BY username");
            JComboBox<String> bounty = combo("SELECT bounty_id, title FROM Bounty WHERE status='Active' ORDER BY bounty_id");
            JTextArea steps = new JTextArea("1. \n2. \n3. ", 5, 25);
            if (!form("Submit a report", new String[]{"Hacker:", "Bounty:", "Exploit steps:"},
                      hacker, bounty, new JScrollPane(steps))) return;
            if (steps.getText().trim().isEmpty()) { message("Exploit steps are required."); return; }

            // new reports are Pending, use the bounty's category, and get today's date by default.
            // if the hacker never accepted the bounty, the foreign key to Accepts rejects this.
            int b = idOf(bounty);
            update("INSERT INTO Report (report_id, hacker_id, bounty_id, category_id, exploit_steps) " +
                   "VALUES (?, ?, ?, (SELECT category_id FROM Bounty WHERE bounty_id=?), ?)",
                   nextId("Report", "report_id"), idOf(hacker), b, b, steps.getText().trim());
            message("Report submitted (Pending).");
        } catch (SQLException e) { sqlError(e); }
    }

    private void reviewReport(int id) {
        try {
            Object[] row = getRow("SELECT status, hacker_id FROM Report WHERE report_id=?", id);
            JComboBox<String> status = new JComboBox<>(new String[]{"Pending", "Triaged", "Resolved", "Duplicate"});
            status.setSelectedItem(row[0]);
            if (!form("Review report " + id, new String[]{"Status:"}, status)) return;
            String s = (String) status.getSelectedItem();

            if (!s.equals("Resolved") && count("SELECT COUNT(*) FROM Payout WHERE report_id=?", id) > 0) {
                message("This report was already paid, so it has to stay Resolved.");
                return;
            }
            // the reviewer is the company that owns the bounty (none while Pending),
            // and the hacker's reputation is 10 x their Resolved reports
            update("UPDATE Report SET status=?, reviewed_by_company_id = CASE WHEN ?='Pending' THEN NULL " +
                   "ELSE (SELECT company_id FROM Bounty WHERE bounty_id=Report.bounty_id) END WHERE report_id=?", s, s, id);
            updateReputation((Integer) row[1]);
            message("Report " + id + " is now " + s + ".");
        } catch (SQLException e) { sqlError(e); }
    }

    private void deleteReport(int id) {
        try {
            Object[] row = getRow("SELECT hacker_id FROM Report WHERE report_id=?", id);
            if (delete("report", "DELETE FROM Report WHERE report_id=?", id)) updateReputation((Integer) row[0]);
        } catch (SQLException e) { sqlError(e); }
    }

    private void updateReputation(int hackerId) throws SQLException {
        update("UPDATE Hacker SET reputation_score = 10 * (SELECT COUNT(*) FROM Report " +
               "WHERE hacker_id=? AND status='Resolved') WHERE hacker_id=?", hackerId, hackerId);
    }

    // shows everything about one report, like the movie details window in the IMDb app
    private void reportDetails(int id) {
        try {
            Object[] r = getRow("SELECT h.username, b.title, c.company_name, v.name, r.status, r.submission_date, " +
                "rc.company_name, p.amount, p.payment_date, r.exploit_steps FROM Report r " +
                "JOIN Hacker h ON h.hacker_id=r.hacker_id JOIN Bounty b ON b.bounty_id=r.bounty_id " +
                "JOIN Company c ON c.company_id=b.company_id JOIN VulnerabilityCategory v ON v.category_id=r.category_id " +
                "LEFT JOIN Company rc ON rc.company_id=r.reviewed_by_company_id " +
                "LEFT JOIN Payout p ON p.report_id=r.report_id WHERE r.report_id=?", id);
            String s = "REPORT " + id + "\n\n"
                + "Hacker:       " + r[0] + "\n"
                + "Bounty:       " + r[1] + "\n"
                + "Company:      " + r[2] + "\n"
                + "Category:     " + r[3] + "\n"
                + "Status:       " + r[4] + "\n"
                + "Submitted:    " + r[5] + "\n"
                + "Reviewed by:  " + (r[6] == null ? "not reviewed yet" : r[6]) + "\n"
                + "Payout:       " + (r[7] == null ? "not paid" : r[7] + " on " + r[8]) + "\n\n"
                + "EXPLOIT STEPS\n" + r[9];
            JTextArea area = new JTextArea(s, 18, 55);
            area.setEditable(false);
            area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            JOptionPane.showMessageDialog(frame, new JScrollPane(area), "Report details", JOptionPane.INFORMATION_MESSAGE);
        } catch (SQLException e) { sqlError(e); }
    }

    // PAYOUTS

    private JPanel payoutsTab() {
        JPanel p = basePanel();
        JTextField search = new JTextField();
        JButton find = new JButton("Search");
        JTable results = table();
        Runnable runSearch = () -> query(results,
            "SELECT p.payout_id, p.report_id, h.username, c.company_name, p.amount, p.payment_date, p.transaction_method " +
            "FROM Payout p JOIN Hacker h ON h.hacker_id=p.hacker_id JOIN Company c ON c.company_id=p.company_id " +
            "WHERE LOWER(h.username) LIKE LOWER(?) ORDER BY p.payout_id",
            "%" + search.getText().trim() + "%", "ID", "Report", "Hacker", "Company", "Amount", "Date", "Method");
        find.addActionListener(e -> runSearch.run());
        search.addActionListener(e -> runSearch.run());

        JButton add = new JButton("Pay a resolved report");
        JButton edit = new JButton("Edit");
        JButton delete = new JButton("Delete");
        add.addActionListener(e -> { payoutForm(null); runSearch.run(); });
        edit.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) { payoutForm(id); runSearch.run(); }
        });
        delete.addActionListener(e -> {
            Integer id = selectedId(results);
            if (id != null) { delete("payout", "DELETE FROM Payout WHERE payout_id=?", id); runSearch.run(); }
        });

        p.add(searchBar("Hacker username:", search, find), BorderLayout.NORTH);
        p.add(new JScrollPane(results), BorderLayout.CENTER);
        p.add(buttons(add, edit, delete), BorderLayout.SOUTH);
        runSearch.run();
        return p;
    }

    private void payoutForm(Integer id) {
        try {
            JComboBox<String> report;
            JTextField amount = new JTextField(20);
            JComboBox<String> method = new JComboBox<>(new String[]{"Bank Transfer", "PayPal", "Crypto", "Check"});
            if (id == null) {
                // only Resolved reports that haven't been paid yet can be paid
                report = combo("SELECT r.report_id, h.username || ' - ' || b.title FROM Report r " +
                    "JOIN Hacker h ON h.hacker_id=r.hacker_id JOIN Bounty b ON b.bounty_id=r.bounty_id " +
                    "WHERE r.status='Resolved' AND r.report_id NOT IN (SELECT report_id FROM Payout) ORDER BY r.report_id");
            } else {
                Object[] row = getRow("SELECT report_id, amount, transaction_method FROM Payout WHERE payout_id=?", id);
                report = new JComboBox<>(new String[]{row[0] + " - (this payout's report)"});
                amount.setText(text(row[1]));
                method.setSelectedItem(row[2]);
            }
            if (!form(id == null ? "Pay a report" : "Edit payout " + id,
                      new String[]{"Report:", "Amount:", "Method:"}, report, amount, method)) return;

            int reportId = idOf(report);
            BigDecimal a = money(amount.getText());
            BigDecimal reward = (BigDecimal) getRow("SELECT b.reward_amount FROM Report r " +
                "JOIN Bounty b ON b.bounty_id=r.bounty_id WHERE r.report_id=?", reportId)[0];
            if (a == null) { message("Amount must be a number greater than 0."); return; }
            if (a.compareTo(reward) > 0) { message("A payout can't be more than the bounty reward (" + reward + ")."); return; }

            if (id == null) {
                // the company and hacker come from the report; the date defaults to today
                update("INSERT INTO Payout (payout_id, company_id, hacker_id, report_id, amount, transaction_method) " +
                       "SELECT ?, b.company_id, r.hacker_id, r.report_id, ?, ? FROM Report r " +
                       "JOIN Bounty b ON b.bounty_id=r.bounty_id WHERE r.report_id=?",
                       nextId("Payout", "payout_id"), a, method.getSelectedItem(), reportId);
                message("Payout recorded.");
            } else {
                update("UPDATE Payout SET amount=?, transaction_method=? WHERE payout_id=?", a, method.getSelectedItem(), id);
                message("Payout updated.");
            }
        } catch (SQLException e) { sqlError(e); }
    }

    // QUERIES

    private static final String[] QUERY_NAMES = {
        "1. Payout history (join)",
        "2. Total and average payout per company (aggregate)",
        "3. Bounties that pay more than average (subquery)",
        "4. Hackers who reported on every bounty they accepted",
        "5. Top 5 hackers by money earned (ranking)",
        "6. Resolved reports that haven't been paid yet"
    };

    private static final String[] QUERIES = {
        "SELECT p.payout_id, h.username, c.company_name, b.title, p.amount, p.payment_date " +
        "FROM Payout p JOIN Hacker h ON p.hacker_id = h.hacker_id " +
        "JOIN Company c ON p.company_id = c.company_id " +
        "JOIN Report r ON p.report_id = r.report_id " +
        "JOIN Bounty b ON r.bounty_id = b.bounty_id " +
        "ORDER BY p.payment_date DESC",

        "SELECT c.company_name, COUNT(*) AS num_payouts, SUM(p.amount) AS total_paid, ROUND(AVG(p.amount), 2) AS avg_payout " +
        "FROM Company c JOIN Payout p ON c.company_id = p.company_id " +
        "GROUP BY c.company_name ORDER BY total_paid DESC",

        "SELECT title, reward_amount FROM Bounty " +
        "WHERE reward_amount > (SELECT AVG(reward_amount) FROM Bounty) " +
        "ORDER BY reward_amount DESC",

        "SELECT h.username FROM Hacker h JOIN Accepts a ON h.hacker_id = a.hacker_id " +
        "GROUP BY h.hacker_id, h.username " +
        "HAVING COUNT(*) = (SELECT COUNT(DISTINCT r.bounty_id) FROM Report r WHERE r.hacker_id = h.hacker_id)",

        "SELECT h.username, SUM(p.amount) AS total_earned FROM Hacker h " +
        "JOIN Payout p ON h.hacker_id = p.hacker_id " +
        "GROUP BY h.username ORDER BY total_earned DESC LIMIT 5",

        "SELECT r.report_id, h.username, b.title, b.reward_amount FROM Report r " +
        "JOIN Hacker h ON r.hacker_id = h.hacker_id " +
        "JOIN Bounty b ON r.bounty_id = b.bounty_id " +
        "WHERE r.status = 'Resolved' AND r.report_id NOT IN (SELECT report_id FROM Payout)"
    };

    private JPanel queriesTab() {
        JPanel p = basePanel();
        JComboBox<String> choice = new JComboBox<>(QUERY_NAMES);
        JButton run = new JButton("Run");
        JTable results = table();
        run.addActionListener(e -> runReport(results, QUERIES[choice.getSelectedIndex()]));

        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.add(new JLabel("Query:"), BorderLayout.WEST);
        top.add(choice, BorderLayout.CENTER);
        top.add(run, BorderLayout.EAST);
        p.add(top, BorderLayout.NORTH);
        p.add(new JScrollPane(results), BorderLayout.CENTER);
        return p;
    }

    // like query(), but the column names come from the SQL itself
    private void runReport(JTable table, String sql) {
        try (PreparedStatement ps = db.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            int n = rs.getMetaData().getColumnCount();
            String[] columns = new String[n];
            for (int i = 0; i < n; i++) columns[i] = rs.getMetaData().getColumnLabel(i + 1);
            java.util.List<Object[]> rows = new java.util.ArrayList<>();
            while (rs.next()) {
                Object[] row = new Object[n];
                for (int i = 0; i < n; i++) row[i] = rs.getObject(i + 1);
                rows.add(row);
            }
            setRows(table, columns, rows);
        } catch (SQLException e) { sqlError(e); }
    }

    // JAVA SWING HELPERS

    private JPanel basePanel() {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        return p;
    }

    private JPanel searchBar(String label, JTextField field, JButton button) {
        JPanel p = new JPanel(new BorderLayout(8, 0));
        p.add(new JLabel(label), BorderLayout.WEST);
        p.add(field, BorderLayout.CENTER);
        p.add(button, BorderLayout.EAST);
        return p;
    }

    private JPanel buttons(JButton... list) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT));
        for (JButton b : list) p.add(b);
        return p;
    }

    private JTable table() {
        JTable t = new JTable();
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        t.setAutoCreateRowSorter(true);
        return t;
    }

    private void setRows(JTable table, String[] columns, java.util.List<Object[]> rows) {
        table.setModel(new DefaultTableModel(rows.toArray(new Object[0][]), columns) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        });
        table.setFillsViewportHeight(true);
    }

    // shows a small form with labels and fields; returns true if the user pressed OK
    private boolean form(String title, String[] labels, JComponent... fields) {
        JPanel p = new JPanel(new GridLayout(0, 2, 6, 6));
        for (int i = 0; i < labels.length; i++) {
            p.add(new JLabel(labels[i]));
            p.add(fields[i]);
        }
        return JOptionPane.showConfirmDialog(frame, p, title, JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION;
    }

    // drop-down list where each item looks like "3 - Redwood Retail"
    private JComboBox<String> combo(String sql) throws SQLException {
        JComboBox<String> box = new JComboBox<>();
        try (PreparedStatement ps = db.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) box.addItem(rs.getInt(1) + " - " + rs.getString(2));
        }
        return box;
    }

    // reads the id back out of a combo item like "3 - Redwood Retail"
    private int idOf(JComboBox<String> box) {
        return Integer.parseInt(box.getSelectedItem().toString().split(" - ")[0]);
    }

    private Integer selectedId(JTable table) {
        int row = table.getSelectedRow();
        if (row < 0) { message("Select a row first."); return null; }
        row = table.convertRowIndexToModel(row);
        return Integer.parseInt(table.getModel().getValueAt(row, 0).toString());
    }

    private void message(String text) {
        JOptionPane.showMessageDialog(frame, text);
    }

    // INPUT CHECKS

    private boolean isEmail(String s) {
        return s.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    }

    // returns the amount, or null if it isn't a positive number with at most 2 decimals
    private BigDecimal money(String s) {
        try {
            BigDecimal b = new BigDecimal(s.trim());
            if (b.compareTo(BigDecimal.ZERO) <= 0 || b.scale() > 2) return null;
            return b;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String emptyToNull(String s) { return s.isEmpty() ? null : s; }

    private String text(Object o) { return o == null ? "" : o.toString(); }

    // DATABASE HELPERS

    // runs a search with one text parameter and shows the results in the table
    private void query(JTable table, String sql, String parameter, String... columns) {
        try (PreparedStatement ps = db.prepareStatement(sql)) {
            ps.setString(1, parameter);
            try (ResultSet rs = ps.executeQuery()) {
                java.util.List<Object[]> rows = new java.util.ArrayList<>();
                while (rs.next()) {
                    Object[] row = new Object[columns.length];
                    for (int i = 0; i < columns.length; i++) row[i] = rs.getObject(i + 1);
                    rows.add(row);
                }
                setRows(table, columns, rows);
            }
        } catch (SQLException e) { sqlError(e); }
    }

    // opens a pop-up table of rows related to one id (a company's bounties, a hacker's reports, ...)
    private void showRelated(String title, String sql, int id, String... columns) {
        try (PreparedStatement ps = db.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                java.util.List<Object[]> rows = new java.util.ArrayList<>();
                while (rs.next()) {
                    Object[] row = new Object[columns.length];
                    for (int i = 0; i < columns.length; i++) row[i] = rs.getObject(i + 1);
                    rows.add(row);
                }
                if (rows.isEmpty()) { message(title + ":\n(No records found)"); return; }
                JTable t = table();
                setRows(t, columns, rows);
                JScrollPane scroll = new JScrollPane(t);
                scroll.setPreferredSize(new Dimension(650, 300));
                JOptionPane.showMessageDialog(frame, scroll, title, JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (SQLException e) { sqlError(e); }
    }

    // INSERT / UPDATE / DELETE with any number of parameters
    private int update(String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = db.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) ps.setObject(i + 1, params[i]);
            return ps.executeUpdate();
        }
    }

    // one row by id, as an array of values
    private Object[] getRow(String sql, int id) throws SQLException {
        try (PreparedStatement ps = db.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Record " + id + " was not found.");
                Object[] row = new Object[rs.getMetaData().getColumnCount()];
                for (int i = 0; i < row.length; i++) row[i] = rs.getObject(i + 1);
                return row;
            }
        }
    }

    private int count(String sql, int id) throws SQLException {
        return ((Number) getRow(sql, id)[0]).intValue();
    }

    // our ids are plain INTEGER (no SERIAL), so a new id is the largest id + 1
    private int nextId(String table, String column) throws SQLException {
        try (PreparedStatement ps = db.prepareStatement("SELECT COALESCE(MAX(" + column + "), 0) + 1 FROM " + table);
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getInt(1);
        }
    }

    // asks first, then deletes; foreign keys may block it (see sqlError)
    private boolean delete(String what, String sql, int id) {
        if (JOptionPane.showConfirmDialog(frame, "Delete " + what + " " + id + "?", "Confirm",
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return false;
        try {
            update(sql, id);
            message("Deleted " + what + " " + id + ".");
            return true;
        } catch (SQLException e) {
            sqlError(e);
            return false;
        }
    }

    private void sqlError(SQLException e) {
        String msg = e.getMessage();
        String text = "Database error:\n" + msg;
        if (msg.contains("is not present in table \"accepts\"")) {
            text = "This hacker hasn't accepted that bounty yet.\n"
                 + "Go to Hackers, select the hacker and click \"Accept a bounty\" first.";
        } else if (msg.contains("still referenced")) {
            text = "This can't be deleted because other records depend on it\n"
                 + "(for example its bounties, reports or payouts). Delete those first.";
        } else if (msg.contains("duplicate key")) {
            text = "That already exists (duplicate).\n\n" + msg.split("\n")[0];
        }
        JOptionPane.showMessageDialog(frame, text, "Database error", JOptionPane.ERROR_MESSAGE);
    }
}