CREATE TABLE collector_profiles (
    id              UUID PRIMARY KEY,
    display_name    VARCHAR(80) NOT NULL UNIQUE,
    created_at_utc  TIMESTAMPTZ NOT NULL
);

INSERT INTO collector_profiles (id, display_name, created_at_utc) VALUES
    ('a0000000-0000-4000-8000-000000000001', 'Maya Rivera', NOW() AT TIME ZONE 'UTC'),
    ('a0000000-0000-4000-8000-000000000002', 'Daniel Cohen', NOW() AT TIME ZONE 'UTC'),
    ('a0000000-0000-4000-8000-000000000003', 'Elena Rostova', NOW() AT TIME ZONE 'UTC')
ON CONFLICT (display_name) DO NOTHING;
