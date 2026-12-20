-- Milestone 6: Idempotent payments (UNIQUE auction_id) + Immutable append-only audit log.

CREATE TABLE payments (
    id                 UUID           PRIMARY KEY,
    auction_id         UUID           NOT NULL UNIQUE,   -- strict idempotency per auction (guardrail 6)
    winner_id          VARCHAR(64),
    amount             NUMERIC(19, 2) NOT NULL CHECK (amount >= 0),
    reserve_price      NUMERIC(19, 2) NOT NULL CHECK (reserve_price >= 0),
    reserve_met        BOOLEAN        NOT NULL,
    status             VARCHAR(24)    NOT NULL CHECK (status IN ('PENDING_CHECKOUT', 'NOT_REQUIRED', 'COMPLETED', 'FAILED')),
    payment_method     VARCHAR(64),
    provider_reference VARCHAR(128),
    failure_reason     TEXT,
    created_at_utc     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at_utc     TIMESTAMPTZ    NOT NULL DEFAULT now()
);

CREATE TABLE payment_audit_log (
    id              UUID        PRIMARY KEY,
    payment_id      UUID        NOT NULL REFERENCES payments(id),
    auction_id      UUID        NOT NULL,
    from_status     VARCHAR(24),
    to_status       VARCHAR(24) NOT NULL,
    actor           VARCHAR(64) NOT NULL,
    detail          TEXT        NOT NULL,
    recorded_at_utc TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_payment_audit_auction ON payment_audit_log (auction_id, recorded_at_utc ASC);

-- Enforce strict append-only immutability at the PostgreSQL level (AGENTS.md guardrail 6).
CREATE OR REPLACE FUNCTION prevent_audit_log_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'payment_audit_log is strictly append-only: % is forbidden', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_payment_audit_no_update
    BEFORE UPDATE ON payment_audit_log
    FOR EACH ROW EXECUTE FUNCTION prevent_audit_log_mutation();

CREATE TRIGGER trg_payment_audit_no_delete
    BEFORE DELETE ON payment_audit_log
    FOR EACH ROW EXECUTE FUNCTION prevent_audit_log_mutation();
