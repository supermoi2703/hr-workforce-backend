-- Phiên đăng nhập: mỗi dòng ứng với một refresh token (chỉ lưu SHA-256 hash).
-- family_id gom các token sinh ra từ cùng một lần đăng nhập để phát hiện reuse khi rotation.

CREATE TABLE user_sessions
(
    id             uuid PRIMARY KEY     DEFAULT uuidv7(),
    user_id        uuid        NOT NULL,
    token_hash     varchar(64) NOT NULL,
    family_id      uuid        NOT NULL,
    ip_address     varchar(45),
    user_agent     varchar(512),
    expires_at     timestamptz NOT NULL,
    last_used_at   timestamptz,
    revoked_at     timestamptz,
    revoked_reason varchar(50),
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    created_by     uuid,
    updated_by     uuid,
    version        bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_user_sessions_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_user_sessions_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX idx_user_sessions_user_id ON user_sessions (user_id);
CREATE INDEX idx_user_sessions_family_id ON user_sessions (family_id);
CREATE INDEX idx_user_sessions_expires_at ON user_sessions (expires_at);
