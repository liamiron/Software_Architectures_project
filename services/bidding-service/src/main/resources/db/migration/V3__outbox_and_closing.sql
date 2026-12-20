-- Milestone 3: Transactional Outbox (0% data loss) + Fault-Tolerant Auction Closing (ShedLock).

ALTER TABLE auctions
    ADD COLUMN ending_soon_notified BOOLEAN     NOT NULL DEFAULT FALSE,
    ADD COLUMN closed_at_utc        TIMESTAMPTZ;

CREATE INDEX idx_auctions_ending_soon
    ON auctions (end_time_utc ASC)
    WHERE status = 'OPEN' AND ending_soon_notified = FALSE;

CREATE TABLE outbox_events (
    id               UUID        PRIMARY KEY,
    aggregate_id     UUID        NOT NULL,
    routing_key      VARCHAR(64) NOT NULL,
    payload          TEXT        NOT NULL,
    created_at_utc   TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at_utc TIMESTAMPTZ,
    attempts         INTEGER     NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    last_error       TEXT
);

CREATE INDEX idx_outbox_unpublished
    ON outbox_events (created_at_utc ASC)
    WHERE published_at_utc IS NULL;

-- Distributed lock table used by ShedLock across multiple bidding-service replicas.
CREATE TABLE shedlock (
    name       VARCHAR(64)  PRIMARY KEY,
    lock_until TIMESTAMPTZ  NOT NULL,
    locked_at  TIMESTAMPTZ  NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
