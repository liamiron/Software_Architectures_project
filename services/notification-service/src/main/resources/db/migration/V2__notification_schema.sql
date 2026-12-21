CREATE TABLE notifications (
    id               UUID PRIMARY KEY,
    source_event_id  VARCHAR(160) NOT NULL UNIQUE,
    recipient_id     VARCHAR(120) NOT NULL,
    type             VARCHAR(40)  NOT NULL,
    auction_id       UUID         NOT NULL,
    title            VARCHAR(200) NOT NULL,
    message          TEXT         NOT NULL,
    amount           NUMERIC(19, 2),
    created_at_utc   TIMESTAMPTZ  NOT NULL,
    read_at_utc      TIMESTAMPTZ
);

CREATE INDEX idx_notifications_recipient_created
    ON notifications (recipient_id, created_at_utc DESC);

CREATE INDEX idx_notifications_created
    ON notifications (created_at_utc DESC);
