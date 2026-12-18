-- Upgrade an existing admin.sql database to the schema used by chat_app.sql.
-- Adds missing User/E2EE objects; preserves existing rows, IDs, passwords, and logs.
-- Intended for the project's PostgreSQL schema in public. Run via psql.
-- Back up the database before running. Does not insert seed data or DROP objects.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL search_path TO public;

-- Extend existing Admin tables to the User / E2EE schema.
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS public_key TEXT,
    ADD COLUMN IF NOT EXISTS encrypted_private_key TEXT,
    ADD COLUMN IF NOT EXISTS private_key_salt VARCHAR(255);

ALTER TABLE chat_groups
    ADD COLUMN IF NOT EXISTS is_encrypted BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_chat_groups_name_search
    ON chat_groups USING gin (f_unaccent(lower(name)) gin_trgm_ops);

ALTER TABLE messages
    ADD COLUMN IF NOT EXISTS is_encrypted BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS iv VARCHAR(64),
    ADD COLUMN IF NOT EXISTS key_version INT;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'public.messages'::regclass
          AND conname = 'chk_message_e2ee'
    ) THEN
        ALTER TABLE messages ADD CONSTRAINT chk_message_e2ee
            CHECK (NOT is_encrypted OR
                   (iv IS NOT NULL AND key_version IS NOT NULL AND key_version >= 1));
    END IF;
END;
$$;

CREATE INDEX IF NOT EXISTS idx_messages_direct_pair
    ON messages (LEAST(sender_id, recipient_id), GREATEST(sender_id, recipient_id), sent_at)
    WHERE recipient_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_messages_group_time
    ON messages (group_id, sent_at)
    WHERE group_id IS NOT NULL;

ALTER TABLE spam_reports
    ADD COLUMN IF NOT EXISTS category VARCHAR(100),
    ADD COLUMN IF NOT EXISTS evidence TEXT;

-- ---------------------------------------------------------------------
-- 8. FRIEND REQUESTS (User U6b, U7a-b)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS friend_requests (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sender_id   BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    receiver_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status      VARCHAR(20) NOT NULL DEFAULT 'pending',
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_friend_request_not_self CHECK (sender_id <> receiver_id),
    CONSTRAINT chk_friend_request_status   CHECK (status IN ('pending', 'accepted', 'rejected'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_friend_requests_pending
    ON friend_requests (sender_id, receiver_id) WHERE status = 'pending';
CREATE INDEX IF NOT EXISTS idx_friend_requests_receiver ON friend_requests (receiver_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_friend_requests_sender   ON friend_requests (sender_id, status);

-- ---------------------------------------------------------------------
-- 9. BLOCKED USERS (User U6d, U9)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS blocked_users (
    blocker_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    blocked_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (blocker_id, blocked_id),
    CONSTRAINT chk_block_not_self CHECK (blocker_id <> blocked_id)
);

CREATE INDEX IF NOT EXISTS idx_blocked_users_blocked ON blocked_users (blocked_id);

-- ---------------------------------------------------------------------
-- 10. MESSAGE DELETIONS (Per-user soft hiding of individual messages - U11e)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS message_deletions (
    message_id BIGINT NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    user_id    BIGINT NOT NULL REFERENCES users(id)    ON DELETE CASCADE,
    deleted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (message_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_message_deletions_user ON message_deletions (user_id);

-- ---------------------------------------------------------------------
-- 11. CONVERSATION CLEARS (Per-user full history clear - U11d)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS conversation_clears (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users(id)       ON DELETE CASCADE,
    partner_id BIGINT REFERENCES users(id)                ON DELETE CASCADE,
    group_id   BIGINT REFERENCES chat_groups(id)          ON DELETE CASCADE,
    cleared_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_clear_target CHECK (
        (partner_id IS NOT NULL AND group_id IS NULL) OR
        (partner_id IS NULL AND group_id IS NOT NULL)
    ),
    CONSTRAINT chk_clear_not_self CHECK (partner_id IS DISTINCT FROM user_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_conversation_clears_direct
    ON conversation_clears (user_id, partner_id) WHERE partner_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_conversation_clears_group
    ON conversation_clears (user_id, group_id) WHERE group_id IS NOT NULL;

-- ---------------------------------------------------------------------
-- 12. GROUP KEYS (Group E2EE AES-256-GCM key wrapped per member via RSA - U12g)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS group_keys (
    group_id            BIGINT NOT NULL REFERENCES chat_groups(id) ON DELETE CASCADE,
    user_id             BIGINT NOT NULL REFERENCES users(id)       ON DELETE CASCADE,
    encrypted_group_key TEXT   NOT NULL,                -- AES-256 key wrapped with user's RSA-2048 public key (Base64)
    key_version         INT    NOT NULL DEFAULT 1,      -- Incremented on member removal (key rotation)
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (group_id, user_id, key_version),
    CONSTRAINT chk_group_key_version CHECK (key_version >= 1)
);

CREATE INDEX IF NOT EXISTS idx_group_keys_user ON group_keys (user_id, group_id);

COMMIT;
