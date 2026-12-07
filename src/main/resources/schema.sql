CREATE TABLE IF NOT EXISTS review_records (
    review_id VARCHAR(128) PRIMARY KEY,
    request_hash VARCHAR(64) NOT NULL,
    sentiment VARCHAR(16) NOT NULL,
    score DOUBLE PRECISION NOT NULL,
    critical BOOLEAN NOT NULL,
    critical_reason VARCHAR(32) NOT NULL,
    notification_status VARCHAR(32) NOT NULL,
    model_version VARCHAR(64) NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS review_outbox (
    id VARCHAR(36) PRIMARY KEY,
    review_id VARCHAR(128) NOT NULL UNIQUE,
    payload TEXT NOT NULL,
    status VARCHAR(16) NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    delivered_at TIMESTAMP WITH TIME ZONE,
    last_error VARCHAR(1000)
);

CREATE INDEX IF NOT EXISTS idx_review_outbox_pending
    ON review_outbox(status, next_attempt_at, created_at);
