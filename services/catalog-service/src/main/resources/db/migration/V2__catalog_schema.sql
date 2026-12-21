CREATE TABLE artworks (
    id              UUID PRIMARY KEY,
    artist_id       VARCHAR(120) NOT NULL,
    artist_name     VARCHAR(160) NOT NULL,
    title           VARCHAR(200) NOT NULL,
    medium          VARCHAR(120) NOT NULL,
    style           VARCHAR(80)  NOT NULL,
    dimensions      VARCHAR(80)  NOT NULL,
    description     TEXT         NOT NULL,
    object_key      VARCHAR(260) NOT NULL UNIQUE,
    content_type    VARCHAR(100) NOT NULL,
    size_bytes      BIGINT       NOT NULL,
    created_at_utc  TIMESTAMPTZ  NOT NULL
);

CREATE TABLE catalog_auctions (
    id                 UUID PRIMARY KEY,
    artwork_id         UUID           NOT NULL REFERENCES artworks(id),
    lot_number         VARCHAR(40)    NOT NULL,
    artist_id          VARCHAR(120)   NOT NULL,
    starting_price     NUMERIC(19, 2) NOT NULL,
    reserve_price      NUMERIC(19, 2) NOT NULL,
    current_price      NUMERIC(19, 2) NOT NULL,
    highest_bidder_id  VARCHAR(120),
    bid_count          INTEGER        NOT NULL DEFAULT 0,
    status             VARCHAR(20)    NOT NULL,
    start_time_utc     TIMESTAMPTZ    NOT NULL,
    end_time_utc       TIMESTAMPTZ    NOT NULL,
    created_at_utc     TIMESTAMPTZ    NOT NULL
);

CREATE INDEX idx_catalog_auctions_status_end
    ON catalog_auctions (status, end_time_utc ASC);

CREATE INDEX idx_catalog_auctions_price
    ON catalog_auctions (current_price);

CREATE TABLE watchlist_items (
    user_id         VARCHAR(120) NOT NULL,
    auction_id      UUID         NOT NULL REFERENCES catalog_auctions(id) ON DELETE CASCADE,
    created_at_utc  TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (user_id, auction_id)
);

CREATE INDEX idx_watchlist_user
    ON watchlist_items (user_id, created_at_utc DESC);

CREATE TABLE outbox_events (
    id               UUID PRIMARY KEY,
    aggregate_id     UUID         NOT NULL,
    routing_key      VARCHAR(80)  NOT NULL,
    payload          TEXT         NOT NULL,
    status           VARCHAR(20)  NOT NULL,
    created_at_utc   TIMESTAMPTZ  NOT NULL,
    published_at_utc TIMESTAMPTZ
);

CREATE INDEX idx_catalog_outbox_pending
    ON outbox_events (created_at_utc ASC)
    WHERE status = 'PENDING';
