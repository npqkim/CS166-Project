-- Bounty Hunter: PostgreSQL schema
-- Run on a clean database:  psql -d <dbname> -f bounty_hunter_tables.sql

-- Cleanup (lets the script be re-run safely)
DROP TABLE IF EXISTS Payout, Report, CollaboratesWith, Accepts, Bounty,
                     VulnerabilityCategory, Hacker, Company CASCADE;


CREATE TABLE Company (
    company_id       INTEGER       NOT NULL,
    company_name     VARCHAR(64)   NOT NULL UNIQUE,
    contact_email    VARCHAR(255)  NOT NULL UNIQUE,
    industry         VARCHAR(64),
    verified_status  BOOLEAN       NOT NULL DEFAULT FALSE,
    PRIMARY KEY (company_id),
    CHECK (contact_email LIKE '%_@_%._%')
);

CREATE TABLE Hacker (
    hacker_id         INTEGER       NOT NULL,
    username          VARCHAR(64)   NOT NULL UNIQUE,
    email             VARCHAR(255)  NOT NULL UNIQUE,
    reputation_score  INTEGER       NOT NULL DEFAULT 0,
    join_date         DATE          NOT NULL DEFAULT CURRENT_DATE,
    PRIMARY KEY (hacker_id),
    CHECK (reputation_score >= 0),
    CHECK (email LIKE '%_@_%._%')
);

CREATE TABLE VulnerabilityCategory (
    category_id          INTEGER      NOT NULL,
    name                 VARCHAR(64)  NOT NULL UNIQUE,
    description          TEXT,
    base_severity_level  VARCHAR(8)   NOT NULL,
    PRIMARY KEY (category_id),
    CHECK (base_severity_level IN ('Low', 'Medium', 'High', 'Critical'))
);

-- Lists (Company to Bounty, 1:N) and ConfirmsReport,TakesDownBounty (Company to Bounty, 1:N)
CREATE TABLE Bounty (
    bounty_id             INTEGER        NOT NULL,
    company_id            INTEGER        NOT NULL,
    category_id           INTEGER        NOT NULL,
    title                 VARCHAR(128)   NOT NULL,
    target_url            VARCHAR(255)   NOT NULL,
    reward_amount         DECIMAL(12,2)  NOT NULL,
    status                VARCHAR(8)     NOT NULL DEFAULT 'Active',
    closed_by_company_id  INTEGER,
    PRIMARY KEY (bounty_id),
    UNIQUE (company_id, title),
    FOREIGN KEY (company_id) REFERENCES Company(company_id),
    FOREIGN KEY (category_id) REFERENCES VulnerabilityCategory(category_id),
    FOREIGN KEY (closed_by_company_id) REFERENCES Company(company_id),
    CHECK (reward_amount > 0),
    CHECK (target_url LIKE 'http://%' OR target_url LIKE 'https://%'),
    CHECK (status IN ('Active', 'Paused', 'Closed')),
    CHECK (closed_by_company_id IS NULL OR closed_by_company_id = company_id),
    CHECK ((status = 'Closed') = (closed_by_company_id IS NOT NULL))
);

-- Hacker to Bounty relationship (M:N)
CREATE TABLE Accepts (
    hacker_id  INTEGER  NOT NULL,
    bounty_id  INTEGER  NOT NULL,
    PRIMARY KEY (hacker_id, bounty_id),
    FOREIGN KEY (hacker_id) REFERENCES Hacker(hacker_id) ON DELETE CASCADE,
    FOREIGN KEY (bounty_id) REFERENCES Bounty(bounty_id) ON DELETE CASCADE
);

-- Hacker to Hacker relationship (unary M:N)
CREATE TABLE CollaboratesWith (
    hacker_id        INTEGER  NOT NULL,
    collaborator_id  INTEGER  NOT NULL,
    PRIMARY KEY (hacker_id, collaborator_id),
    FOREIGN KEY (hacker_id) REFERENCES Hacker(hacker_id) ON DELETE CASCADE,
    FOREIGN KEY (collaborator_id) REFERENCES Hacker(hacker_id) ON DELETE CASCADE,
    CHECK (hacker_id < collaborator_id)
);

-- Submit (Hacker to Report, 1:N), Review (Company to Report, 1:N),
-- CategoryListedAs (VulnerabilityCategory to Report, 1:N)
CREATE TABLE Report (
    report_id               INTEGER      NOT NULL,
    hacker_id               INTEGER      NOT NULL,
    bounty_id               INTEGER      NOT NULL,
    category_id             INTEGER      NOT NULL,
    reviewed_by_company_id  INTEGER,
    exploit_steps           TEXT         NOT NULL,
    status                  VARCHAR(16)  NOT NULL DEFAULT 'Pending',
    submission_date         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (report_id),
    FOREIGN KEY (hacker_id, bounty_id) REFERENCES Accepts(hacker_id, bounty_id),
    FOREIGN KEY (bounty_id) REFERENCES Bounty(bounty_id),
    FOREIGN KEY (category_id) REFERENCES VulnerabilityCategory(category_id),
    FOREIGN KEY (reviewed_by_company_id) REFERENCES Company(company_id),
    CHECK (status IN ('Pending', 'Triaged', 'Resolved', 'Duplicate')),
    CHECK (status = 'Pending' OR reviewed_by_company_id IS NOT NULL),
    CHECK (length(trim(exploit_steps)) > 0)
);

-- Company to Hacker relationship (M:N), one payout per report
CREATE TABLE Payout (
    payout_id           INTEGER        NOT NULL,
    company_id          INTEGER        NOT NULL,
    hacker_id           INTEGER        NOT NULL,
    report_id           INTEGER        NOT NULL UNIQUE,
    amount              DECIMAL(12,2)  NOT NULL,
    payment_date        DATE           NOT NULL DEFAULT CURRENT_DATE,
    transaction_method  VARCHAR(32)    NOT NULL,
    PRIMARY KEY (payout_id),
    FOREIGN KEY (company_id) REFERENCES Company(company_id),
    FOREIGN KEY (hacker_id) REFERENCES Hacker(hacker_id),
    FOREIGN KEY (report_id) REFERENCES Report(report_id),
    CHECK (amount > 0),
    CHECK (transaction_method IN ('Bank Transfer', 'PayPal', 'Crypto', 'Check'))
);
