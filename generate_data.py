"""
Synthetic data generator for the Bounty Hunter database.

Usage:
    python3 generate_data.py                 # small dataset -> bounty_hunter_data/
    python3 generate_data.py --scale 50      # large dataset for query/performance testing
    python3 generate_data.py --seed 7 --out other_folder

Output: one comma-separated .txt file per table (header row first, empty
field = NULL) and load_data.sql, which loads them with \\copy.

How the data is generated
- Every value is invented. Names are built from word lists, emails use the
  reserved example.com / example.org domains, and URLs use example.* hosts,
  so no real people, companies or systems appear in the data.
- A fixed random seed (default 42) makes the output identical on every run.
- Records are generated in foreign-key order and obey every rule from the
  business-rules section, including rules that are not declarative constraints:
    * reports are only filed on bounties the hacker accepted
    * reviewers are always the company that owns the bounty
    * only Resolved reports are paid; payouts go to the report's hacker from
      the bounty's company and never exceed the reward
    * reputation_score = 10 x the hacker's number of Resolved reports
    * dates are consistent (join_date <= submission_date <= payment_date)
- A few edge cases are planted on purpose so queries have something to find
  (see EDGE CASES below).
"""
import argparse
import random
from datetime import date, datetime, timedelta

TODAY = date(2026, 11, 18)

CATEGORIES = [
    # name, description, severity
    ("SQL Injection", "Untrusted input changes a database query.", "Critical"),
    ("Cross-Site Scripting", "Injected script runs in another user's browser.", "High"),
    ("Authentication Bypass", "Access gained without valid credentials.", "Critical"),
    ("Insecure Direct Object Reference", "Changing an ID exposes another user's data.", "High"),
    ("Cross-Site Request Forgery", "A user is tricked into sending an unwanted request.", "Medium"),
    ("Server-Side Request Forgery", "The server is made to call an attacker-chosen URL.", "High"),
    ("Information Disclosure", "Sensitive details leak through errors or responses.", "Low"),
    ("Open Redirect", "A link on the site sends users to an outside URL.", "Low"),
]
UNUSED_CATEGORY = "Open Redirect"   # EDGE CASE: category with no bounties

REWARD_RANGE = {"Critical": (2000, 10000), "High": (800, 4000),
                "Medium": (300, 1500), "Low": (100, 500)}

CO_PREFIX = ["Bluepine", "Cobalt", "Driftwood", "Emberline", "Foxglove", "Granite",
             "Harborview", "Ironleaf", "Juniper", "Kestrel", "Lumen", "Meridian",
             "Northfield", "Oakridge", "Pinecrest", "Quarry", "Redwood", "Silverlake"]
CO_SUFFIX = ["Labs", "Systems", "Health", "Bank", "Retail", "Cloud", "Media", "Logistics"]
INDUSTRY = {"Labs": "Technology", "Systems": "Technology", "Health": "Healthcare",
            "Bank": "Finance", "Retail": "E-commerce", "Cloud": "Technology",
            "Media": "Media", "Logistics": "Transportation"}
TARGETS = ["Login API", "Checkout Page", "Admin Portal", "Mobile API", "Password Reset",
           "File Upload", "Search Endpoint", "User Profile Page", "Payments API",
           "Partner Dashboard", "Support Chat", "Webhook Handler"]
ADJ = ["silent", "rapid", "crimson", "binary", "hollow", "lunar", "static", "cipher",
       "quiet", "rogue", "neon", "frozen", "patch", "zero", "shadow", "kernel"]
NOUN = ["fox", "owl", "byte", "wolf", "spark", "raven", "packet", "ghost", "lynx",
        "falcon", "otter", "comet", "shell", "viper", "panda", "moth"]
METHODS = ["Bank Transfer", "PayPal", "Crypto", "Check"]
METHOD_WEIGHTS = [5, 3, 1, 1]


def q(v):
    """Format a Python value as a SQL literal."""
    if v is None:
        return "NULL"
    if isinstance(v, bool):
        return "TRUE" if v else "FALSE"
    if isinstance(v, (int, float)):
        return str(v)
    if isinstance(v, datetime):
        return f"'{v:%Y-%m-%d %H:%M:%S}'"
    if isinstance(v, date):
        return f"'{v.isoformat()}'"
    return "'" + str(v).replace("'", "''") + "'"


TABLES = []   # (table, cols, rows) collected for the .txt export


def insert(table, cols, rows):
    TABLES.append((table, cols, rows))
    if not rows:
        return ""
    body = ",\n".join("    (" + ", ".join(q(v) for v in r) + ")" for r in rows)
    return f"INSERT INTO {table} ({', '.join(cols)}) VALUES\n{body};\n\n"


def rand_date(rng, start, end):
    return start + timedelta(days=rng.randint(0, (end - start).days))


def generate(scale, seed):
    rng = random.Random(seed)

    # ---- VulnerabilityCategory -------------------------------------------
    categories = [(i + 1, n, d, s) for i, (n, d, s) in enumerate(CATEGORIES)]
    cat_sev = {c[0]: c[3] for c in categories}
    usable_cats = [c[0] for c in categories if c[1] != UNUSED_CATEGORY]

    # ---- Company ---------------------------------------------------------
    n_companies = 10 * scale
    names = [f"{p} {s}" for p in CO_PREFIX for s in CO_SUFFIX]
    rng.shuffle(names)
    companies = []
    for i in range(n_companies):
        base = names[i % len(names)]
        name = base if i < len(names) else f"{base} {i // len(names) + 1}"
        slug = name.lower().replace(" ", "")
        verified = rng.random() < 0.8
        companies.append((i + 1, name, f"security@{slug}.example.com",
                          INDUSTRY[base.split()[1]], verified))
    # EDGE CASE: last company is unverified and gets no bounties
    last = companies[-1]
    companies[-1] = (last[0], last[1], last[2], last[3], False)
    verified_ids = [c[0] for c in companies if c[4]]

    # ---- Hacker ----------------------------------------------------------
    n_hackers = 25 * scale
    hackers, used = [], set()
    for i in range(n_hackers):
        while True:
            u = f"{rng.choice(ADJ)}_{rng.choice(NOUN)}{rng.randint(1, 99)}"
            if u not in used:
                used.add(u)
                break
        hackers.append({"id": i + 1, "username": u, "email": f"{u}@example.org",
                        "join": rand_date(rng, date(2023, 1, 1), date(2025, 12, 31)),
                        "rep": 0})
    # EDGE CASE: newest hacker joined recently and never accepts a bounty
    idle_hacker = hackers[-1]
    idle_hacker["join"] = date(2026, 10, 1)

    # ---- Bounty ----------------------------------------------------------
    bounties, bid = [], 0
    for cid in verified_ids:
        for target in rng.sample(TARGETS, rng.randint(2, 3)):
            bid += 1
            cat = rng.choice(usable_cats)
            lo, hi = REWARD_RANGE[cat_sev[cat]]
            reward = round(rng.randint(lo, hi) / 50) * 50
            status = rng.choices(["Active", "Paused", "Closed"], [6, 2, 2])[0]
            slug = target.lower().replace(" ", "-")
            bounties.append({"id": bid, "company": cid, "cat": cat,
                             "title": f"Find {CATEGORIES[cat - 1][0]} in {target}",
                             "url": f"https://{slug}.company{cid}.example.com",
                             "reward": reward, "status": status,
                             "closed_by": cid if status == "Closed" else None})
    # EDGE CASE: one Active bounty that nobody accepts (no reports)
    untouched = bounties[0]
    untouched["status"], untouched["closed_by"] = "Active", None

    # ---- Accepts ---------------------------------------------------------
    accepts = set()
    pickable = [b for b in bounties if b is not untouched]
    for h in hackers:
        if h is idle_hacker:
            continue
        for b in rng.sample(pickable, min(len(pickable), rng.randint(1, 4))):
            accepts.add((h["id"], b["id"]))
    accepts = sorted(accepts)

    # ---- CollaboratesWith --------------------------------------------------
    active_ids = [h["id"] for h in hackers if h is not idle_hacker]
    collabs = set()
    while len(collabs) < 8 * scale:
        a, b = rng.sample(active_ids, 2)
        collabs.add((min(a, b), max(a, b)))
    collabs = sorted(collabs)

    # ---- Report ----------------------------------------------------------
    bmap = {b["id"]: b for b in bounties}
    hmap = {h["id"]: h for h in hackers}
    reports, rid = [], 0
    resolved_on_bounty = {}
    for hid, b_id in accepts:
        if rng.random() > 0.75:
            continue                      # accepted but never reported
        b = bmap[b_id]
        for _ in range(rng.choices([1, 2], [5, 1])[0]):
            rid += 1
            if b["status"] == "Active":
                status = rng.choices(["Pending", "Triaged", "Resolved", "Duplicate"],
                                     [3, 2, 3, 1])[0]
            else:                         # paused/closed bounties have finished reviews
                status = rng.choices(["Resolved", "Duplicate", "Triaged"], [6, 1, 1])[0]
            # a bounty's first Resolved report is the original; later ones are duplicates
            if status == "Resolved" and b_id in resolved_on_bounty and rng.random() < 0.3:
                status = "Duplicate"
            if status == "Resolved":
                resolved_on_bounty.setdefault(b_id, rid)
            cat = b["cat"] if rng.random() < 0.85 else rng.choice(usable_cats)
            start = max(hmap[hid]["join"], date(2025, 1, 1))
            sub = datetime.combine(rand_date(rng, start, TODAY - timedelta(days=8)),
                                   datetime.min.time()) + timedelta(
                hours=rng.randint(0, 23), minutes=rng.randint(0, 59))
            reports.append({"id": rid, "hacker": hid, "bounty": b_id, "cat": cat,
                            "reviewer": None if status == "Pending" else b["company"],
                            "steps": f"1. Open the {b['title'].split(' in ')[1]}. "
                                     f"2. Send a crafted request testing for "
                                     f"{CATEGORIES[cat - 1][0].lower()}. "
                                     f"3. Observe the unexpected response.",
                            "status": status, "submitted": sub})

    # EDGE CASE: make sure at least one report's category differs from its bounty's
    if all(r["cat"] == bmap[r["bounty"]]["cat"] for r in reports):
        r = reports[-1]
        r["cat"] = next(c for c in usable_cats if c != bmap[r["bounty"]]["cat"])

    # ---- Payout ----------------------------------------------------------
    resolved = [r for r in reports if r["status"] == "Resolved"]
    # EDGE CASE: newest Resolved report is not paid yet
    unpaid = max(resolved, key=lambda r: r["submitted"])
    payouts, pid = [], 0
    for r in sorted(resolved, key=lambda r: r["id"]):
        hmap[r["hacker"]]["rep"] += 10
        if r is unpaid:
            continue
        b = bmap[r["bounty"]]
        pid += 1
        amount = b["reward"] if rng.random() < 0.8 else round(b["reward"] * 0.5, 2)
        pay = min(r["submitted"].date() + timedelta(days=rng.randint(7, 45)), TODAY)
        payouts.append((pid, b["company"], r["hacker"], r["id"], amount, pay,
                        rng.choices(METHODS, METHOD_WEIGHTS)[0]))

    # ---- write SQL -------------------------------------------------------
    out = [f"-- Bounty Hunter synthetic data (generate_data.py --scale {scale} --seed {seed})\n"
           "-- All names, emails and URLs are fictional (example.com / example.org).\n"
           "-- Load after bounty_hunter_tables.sql.\n\n", "BEGIN;\n\n"]
    out.append(insert("VulnerabilityCategory",
                      ["category_id", "name", "description", "base_severity_level"],
                      categories))
    out.append(insert("Company", ["company_id", "company_name", "contact_email",
                                  "industry", "verified_status"], companies))
    out.append(insert("Hacker", ["hacker_id", "username", "email", "reputation_score",
                                 "join_date"],
                      [(h["id"], h["username"], h["email"], h["rep"], h["join"])
                       for h in hackers]))
    out.append(insert("Bounty", ["bounty_id", "company_id", "category_id", "title",
                                 "target_url", "reward_amount", "status",
                                 "closed_by_company_id"],
                      [(b["id"], b["company"], b["cat"], b["title"], b["url"],
                        b["reward"], b["status"], b["closed_by"]) for b in bounties]))
    out.append(insert("Accepts", ["hacker_id", "bounty_id"], accepts))
    out.append(insert("CollaboratesWith", ["hacker_id", "collaborator_id"], collabs))
    out.append(insert("Report", ["report_id", "hacker_id", "bounty_id", "category_id",
                                 "reviewed_by_company_id", "exploit_steps", "status",
                                 "submission_date"],
                      [(r["id"], r["hacker"], r["bounty"], r["cat"], r["reviewer"],
                        r["steps"], r["status"], r["submitted"]) for r in reports]))
    out.append(insert("Payout", ["payout_id", "company_id", "hacker_id", "report_id",
                                 "amount", "payment_date", "transaction_method"], payouts))
    out.append("COMMIT;\n")
    return "".join(out)


def txt_value(v):
    if v is None:
        return ""                                   # empty field = NULL
    if isinstance(v, bool):
        return "true" if v else "false"
    if isinstance(v, datetime):
        return f"{v:%Y-%m-%d %H:%M:%S}"
    if isinstance(v, date):
        return v.isoformat()
    return str(v)


def write_txt(folder):
    """One comma-separated .txt file per table, with a header row."""
    import csv, os
    os.makedirs(folder, exist_ok=True)
    order = []
    for table, cols, rows in TABLES:
        path = os.path.join(folder, f"{table.lower()}.txt")
        with open(path, "w", newline="") as f:
            w = csv.writer(f)
            w.writerow(cols)
            for r in rows:
                w.writerow([txt_value(v) for v in r])
        order.append((table, cols, os.path.basename(path)))
    with open(os.path.join(folder, "load_data.sql"), "w") as f:
        f.write("-- Loads the .txt files into the Bounty Hunter tables.\n"
                "-- Run from inside this folder, after bounty_hunter_tables.sql:\n"
                "--   psql -d <dbname> -f load_data.sql\n\n"
                "BEGIN;\n")
        for table, cols, name in order:
            f.write(f"\\copy {table} ({', '.join(cols)}) FROM '{name}' "
                    "WITH (FORMAT csv, HEADER true)\n")
        f.write("COMMIT;\n")


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--scale", type=int, default=1)
    ap.add_argument("--seed", type=int, default=42)
    ap.add_argument("--out", default="bounty_hunter_data",
                    help="folder for the .txt files and load_data.sql")
    a = ap.parse_args()
    generate(a.scale, a.seed)
    write_txt(a.out)
    print(f"wrote {a.out}/")
