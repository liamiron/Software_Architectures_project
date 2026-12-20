-- Milestone 2: Core bidding tables owned exclusively by bidding-service.
-- Strict chronological ordering is guaranteed by SELECT ... FOR UPDATE on auctions
-- combined with UNIQUE (auction_id, sequence_number) on bids.

CREATE TABLE auctions (
    id                 UUID           PRIMARY KEY,
    artist_id          VARCHAR(64)    NOT NULL,
    starting_price     NUMERIC(19, 2) NOT NULL CHECK (starting_price > 0),
    reserve_price      NUMERIC(19, 2) NOT NULL CHECK (reserve_price >= 0),
    current_price      NUMERIC(19, 2) NOT NULL CHECK (current_price >= starting_price),
    highest_bidder_id  VARCHAR(64),
    bid_count          INTEGER        NOT NULL DEFAULT 0 CHECK (bid_count >= 0),
    status             VARCHAR(16)    NOT NULL CHECK (status IN ('OPEN', 'CLOSED')),
    start_time_utc     TIMESTAMPTZ    NOT NULL,
    end_time_utc       TIMESTAMPTZ    NOT NULL,
    created_at_utc     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CHECK (end_time_utc > start_time_utc)
);

CREATE INDEX idx_auctions_status_end_time ON auctions (status, end_time_utc);

CREATE TABLE bids (
    id                    UUID           PRIMARY KEY,
    auction_id            UUID           NOT NULL REFERENCES auctions(id),
    bidder_id             VARCHAR(64)    NOT NULL,
    amount                NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    sequence_number       BIGINT         NOT NULL CHECK (sequence_number > 0),
    server_timestamp_utc  TIMESTAMPTZ    NOT NULL,
    UNIQUE (auction_id, sequence_number)
);

CREATE INDEX idx_bids_auction_sequence ON bids (auction_id, sequence_number ASC);
