-- Milestone 1 baseline for notification-service.
-- Proves that the service's own role can run migrations in its own database.
-- Real domain tables are added in later milestones as new versioned migrations.
CREATE TABLE service_metadata (
    service_name   VARCHAR(64)  PRIMARY KEY,
    initialized_at TIMESTAMPTZ  NOT NULL DEFAULT now()   -- TIMESTAMPTZ = absolute instant (stored as UTC)
);

INSERT INTO service_metadata (service_name) VALUES ('notification-service');
