CREATE TABLE IF NOT EXISTS worker (
    worker_id UUID PRIMARY KEY,
    worker_name VARCHAR(100) NOT NULL,
    status VARCHAR(10) NOT NULL
        CHECK (status IN ('IDLE', 'BUSY', 'OFFLINE')),
    last_heartbeat TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS task (
    task_id UUID PRIMARY KEY,
    original_input_path TEXT NOT NULL,
    input_path TEXT NOT NULL,
    output_directory TEXT NOT NULL,
    status VARCHAR(10) NOT NULL
        CHECK (status IN ('ACCEPTED', 'QUEUED', 'RUNNING', 'COMPLETED', 'FAILED')),
    assigned_worker_id UUID REFERENCES worker(worker_id),
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE task
    ADD COLUMN IF NOT EXISTS assigned_worker_id UUID REFERENCES worker(worker_id);

ALTER TABLE task
    ADD COLUMN IF NOT EXISTS attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0);
