-- =====================================================================
-- CHATCONNECT - UNIFIED DATABASE CREATION & SEED SCRIPT (PostgreSQL 13+)
-- =====================================================================
-- Preserves 100% of tables, constraints, indexes, triggers, views, and
-- functions from script/admin_module_schema.sql, and extends the schema
-- for the User subsystem & Group E2EE (PRD.md Section 5).
--
-- Usage on an empty database (e.g. "chatconnect"):
--   psql -U postgres -d chatconnect -f script/chat_app.sql
-- =====================================================================

-- ---------------------------------------------------------------------
-- 0a. EXTENSIONS & VIETNAMESE TEXT SUPPORT
-- ---------------------------------------------------------------------
CREATE EXTENSION IF NOT EXISTS unaccent;   -- accent-insensitive search ("nguyen" matches "Nguyễn")
CREATE EXTENSION IF NOT EXISTS pg_trgm;    -- fast ILIKE '%keyword%' searches

-- unaccent() is not IMMUTABLE, so it cannot be used in an index directly.
-- This wrapper makes it indexable.
CREATE OR REPLACE FUNCTION f_unaccent(text) RETURNS text
LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT AS
$$ SELECT public.unaccent('public.unaccent', $1) $$;

-- Vietnamese collation for correct sorting of names (requires PostgreSQL built with ICU, the default on most installs)
CREATE COLLATION IF NOT EXISTS vi_icu (provider = icu, locale = 'vi');

-- ---------------------------------------------------------------------
-- 0b. TYPES
-- ---------------------------------------------------------------------
CREATE TYPE gender_type       AS ENUM ('male', 'female', 'other');
CREATE TYPE account_status    AS ENUM ('active', 'locked');
CREATE TYPE group_member_role AS ENUM ('member', 'admin');
CREATE TYPE spam_status       AS ENUM ('pending', 'resolved', 'dismissed');

-- ---------------------------------------------------------------------
-- 1. USERS (Admin core + E2EE key columns)
-- ---------------------------------------------------------------------
CREATE TABLE users (
    id                    BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username              VARCHAR(50)  NOT NULL,
    password_hash         VARCHAR(255) NOT NULL,          -- PBKDF2WithHmacSHA256 hash, NEVER raw password
    full_name             VARCHAR(100) NOT NULL,
    -- Given name = last word of full_name (Vietnamese convention); auto-generated, for sorting by given name
    first_name            VARCHAR(100) GENERATED ALWAYS AS (substring(trim(full_name) FROM '[^ ]+$')) STORED,
    address               VARCHAR(255),
    date_of_birth         DATE,
    gender                gender_type,
    email                 VARCHAR(255) NOT NULL,
    status                account_status NOT NULL DEFAULT 'active',
    is_admin              BOOLEAN      NOT NULL DEFAULT FALSE,   -- TRUE = system administrator account
    locked_at             TIMESTAMPTZ,
    password_changed_at   TIMESTAMPTZ,
    -- E2EE key material (User subsystem U1, U4, U5, U12g)
    public_key            TEXT,                           -- RSA-2048 X.509 public key (Base64)
    encrypted_private_key TEXT,                           -- RSA-2048 PKCS#8 private key encrypted with password-derived AES key (Base64)
    private_key_salt      VARCHAR(255),                   -- Random PBKDF2 salt (Base64) used to protect private key
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at            TIMESTAMPTZ,                    -- soft delete
    CONSTRAINT chk_users_dob CHECK (date_of_birth IS NULL OR date_of_birth <= CURRENT_DATE)
);

-- Case-insensitive unique indexes, applied only to users that are not soft-deleted
CREATE UNIQUE INDEX uq_users_username ON users (lower(username)) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX uq_users_email    ON users (lower(email))    WHERE deleted_at IS NULL;

CREATE INDEX idx_users_full_name  ON users (lower(full_name));
CREATE INDEX idx_users_first_name ON users (first_name COLLATE "vi_icu");

-- Accent-insensitive search indexes
CREATE INDEX idx_users_fullname_search ON users USING gin (f_unaccent(lower(full_name)) gin_trgm_ops);
CREATE INDEX idx_users_username_search ON users USING gin (f_unaccent(lower(username))  gin_trgm_ops);
CREATE INDEX idx_users_status     ON users (status);
CREATE INDEX idx_users_created_at ON users (created_at);

-- Automatically update updated_at
CREATE OR REPLACE FUNCTION trg_set_updated_at() RETURNS trigger AS $$
BEGIN
    NEW.updated_at := now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER set_users_updated_at
    BEFORE UPDATE ON users
    FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();

-- ---------------------------------------------------------------------
-- 2. LOGIN HISTORY
-- ---------------------------------------------------------------------
CREATE TABLE login_history (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id        BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    logged_in_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    is_success     BOOLEAN NOT NULL DEFAULT TRUE,   -- shown as "Successful" in the UI
    failure_reason VARCHAR(100),                    -- e.g. 'wrong_password', 'account_locked' (only when is_success = FALSE)
    ip_address     INET,
    user_agent     VARCHAR(500),
    CONSTRAINT chk_login_failure_reason CHECK (is_success OR failure_reason IS NOT NULL)
);

CREATE INDEX idx_login_history_time      ON login_history (logged_in_at DESC);
CREATE INDEX idx_login_history_user_time ON login_history (user_id, logged_in_at DESC);

-- ---------------------------------------------------------------------
-- 3. FRIENDSHIPS (undirected relation, each pair stored once with user_id_1 < user_id_2)
-- ---------------------------------------------------------------------
CREATE TABLE friendships (
    user_id_1  BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    user_id_2  BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id_1, user_id_2),
    CONSTRAINT chk_friendship_order CHECK (user_id_1 < user_id_2)
);

CREATE INDEX idx_friendships_user2 ON friendships (user_id_2);

-- All friendship edges in both directions (convenient for querying)
CREATE VIEW v_friend_edges AS
    SELECT user_id_1 AS user_id, user_id_2 AS friend_id, created_at FROM friendships
    UNION ALL
    SELECT user_id_2, user_id_1, created_at FROM friendships;

-- ---------------------------------------------------------------------
-- 4. CHAT GROUPS (Admin core + E2EE flag)
-- ---------------------------------------------------------------------
CREATE TABLE chat_groups (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name         VARCHAR(100) NOT NULL,
    created_by   BIGINT REFERENCES users(id) ON DELETE SET NULL,
    is_encrypted BOOLEAN NOT NULL DEFAULT FALSE,    -- TRUE when Group E2EE (U12g) is enabled
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_chat_groups_name        ON chat_groups (lower(name));
CREATE INDEX idx_chat_groups_created_at  ON chat_groups (created_at);
CREATE INDEX idx_chat_groups_name_search ON chat_groups USING gin (f_unaccent(lower(name)) gin_trgm_ops);

CREATE TABLE group_members (
    group_id  BIGINT NOT NULL REFERENCES chat_groups(id) ON DELETE CASCADE,
    user_id   BIGINT NOT NULL REFERENCES users(id)       ON DELETE CASCADE,
    role      group_member_role NOT NULL DEFAULT 'member',
    joined_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (group_id, user_id)
);

CREATE INDEX idx_group_members_user ON group_members (user_id);
CREATE INDEX idx_group_members_role ON group_members (group_id, role);

-- ---------------------------------------------------------------------
-- 5. MESSAGES (1-1 or group chat; Admin activity stats + E2EE metadata)
-- ---------------------------------------------------------------------
CREATE TABLE messages (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sender_id    BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    recipient_id BIGINT REFERENCES users(id)       ON DELETE CASCADE,  -- 1-1 chat
    group_id     BIGINT REFERENCES chat_groups(id) ON DELETE CASCADE,  -- group chat
    content      TEXT NOT NULL,                                        -- plaintext or Base64 AES-GCM ciphertext when is_encrypted = TRUE
    is_encrypted BOOLEAN NOT NULL DEFAULT FALSE,
    iv           VARCHAR(64),                                          -- Base64 12-byte GCM IV (when is_encrypted = TRUE)
    key_version  INT,                                                  -- references group_keys.key_version (when is_encrypted = TRUE)
    sent_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Exactly one of the two: sent to a person or to a group
    CONSTRAINT chk_message_target CHECK (
        (recipient_id IS NOT NULL AND group_id IS NULL) OR
        (recipient_id IS NULL AND group_id IS NOT NULL)
    ),
    CONSTRAINT chk_message_not_self CHECK (recipient_id IS DISTINCT FROM sender_id),
    CONSTRAINT chk_message_e2ee CHECK (
        NOT is_encrypted OR (iv IS NOT NULL AND key_version IS NOT NULL AND key_version >= 1)
    )
);

CREATE INDEX idx_messages_sender_time ON messages (sender_id, sent_at);
CREATE INDEX idx_messages_sent_at     ON messages (sent_at);
CREATE INDEX idx_messages_group       ON messages (group_id) WHERE group_id IS NOT NULL;
CREATE INDEX idx_messages_direct_pair ON messages (LEAST(sender_id, recipient_id), GREATEST(sender_id, recipient_id), sent_at)
    WHERE recipient_id IS NOT NULL;
CREATE INDEX idx_messages_group_time  ON messages (group_id, sent_at)
    WHERE group_id IS NOT NULL;

-- ---------------------------------------------------------------------
-- 6. APP OPEN LOGS (used for active-user statistics)
-- ---------------------------------------------------------------------
CREATE TABLE app_open_logs (
    id        BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id   BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    opened_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_app_open_logs_time      ON app_open_logs (opened_at);
CREATE INDEX idx_app_open_logs_user_time ON app_open_logs (user_id, opened_at);

-- ---------------------------------------------------------------------
-- 7. SPAM REPORTS (Admin core + category & evidence for User U10)
-- ---------------------------------------------------------------------
CREATE TABLE spam_reports (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    reporter_id      BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reported_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    category         VARCHAR(100),                                      -- e.g. 'Spam / Quảng cáo', 'Quấy rối', 'Lừa đảo'
    reason           TEXT,
    evidence         TEXT,                                              -- quoted message snippet / attached evidence
    status           spam_status NOT NULL DEFAULT 'pending',
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    handled_by       BIGINT REFERENCES users(id) ON DELETE SET NULL,    -- admin who handled it
    handled_at       TIMESTAMPTZ,
    CONSTRAINT chk_spam_not_self CHECK (reporter_id <> reported_user_id)
);

CREATE INDEX idx_spam_created_at ON spam_reports (created_at DESC);
CREATE INDEX idx_spam_reported   ON spam_reports (reported_user_id);

-- ---------------------------------------------------------------------
-- 8. FRIEND REQUESTS (User U6b, U7a-b)
-- ---------------------------------------------------------------------
CREATE TABLE friend_requests (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sender_id   BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    receiver_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status      VARCHAR(20) NOT NULL DEFAULT 'pending',
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_friend_request_not_self CHECK (sender_id <> receiver_id),
    CONSTRAINT chk_friend_request_status   CHECK (status IN ('pending', 'accepted', 'rejected'))
);

CREATE UNIQUE INDEX uq_friend_requests_pending
    ON friend_requests (sender_id, receiver_id) WHERE status = 'pending';
CREATE INDEX idx_friend_requests_receiver ON friend_requests (receiver_id, status, created_at DESC);
CREATE INDEX idx_friend_requests_sender   ON friend_requests (sender_id, status);

-- ---------------------------------------------------------------------
-- 9. BLOCKED USERS (User U6d, U9)
-- ---------------------------------------------------------------------
CREATE TABLE blocked_users (
    blocker_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    blocked_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (blocker_id, blocked_id),
    CONSTRAINT chk_block_not_self CHECK (blocker_id <> blocked_id)
);

CREATE INDEX idx_blocked_users_blocked ON blocked_users (blocked_id);

-- ---------------------------------------------------------------------
-- 10. MESSAGE DELETIONS (Per-user soft hiding of individual messages - U11e)
-- ---------------------------------------------------------------------
CREATE TABLE message_deletions (
    message_id BIGINT NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    user_id    BIGINT NOT NULL REFERENCES users(id)    ON DELETE CASCADE,
    deleted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (message_id, user_id)
);

CREATE INDEX idx_message_deletions_user ON message_deletions (user_id);

-- ---------------------------------------------------------------------
-- 11. CONVERSATION CLEARS (Per-user full history clear - U11d)
-- ---------------------------------------------------------------------
CREATE TABLE conversation_clears (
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

CREATE UNIQUE INDEX uq_conversation_clears_direct
    ON conversation_clears (user_id, partner_id) WHERE partner_id IS NOT NULL;
CREATE UNIQUE INDEX uq_conversation_clears_group
    ON conversation_clears (user_id, group_id) WHERE group_id IS NOT NULL;

-- ---------------------------------------------------------------------
-- 12. GROUP KEYS (Group E2EE AES-256-GCM key wrapped per member via RSA - U12g)
-- ---------------------------------------------------------------------
CREATE TABLE group_keys (
    group_id            BIGINT NOT NULL REFERENCES chat_groups(id) ON DELETE CASCADE,
    user_id             BIGINT NOT NULL REFERENCES users(id)       ON DELETE CASCADE,
    encrypted_group_key TEXT   NOT NULL,                -- AES-256 key wrapped with user's RSA-2048 public key (Base64)
    key_version         INT    NOT NULL DEFAULT 1,      -- Incremented on member removal (key rotation)
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (group_id, user_id, key_version),
    CONSTRAINT chk_group_key_version CHECK (key_version >= 1)
);

CREATE INDEX idx_group_keys_user ON group_keys (user_id, group_id);

-- =====================================================================
-- VIEWS & FUNCTIONS FOR REPORTING FEATURES (100% preserved from Admin)
-- =====================================================================

-- Feature 2: login list in chronological order (time, username, full name)
CREATE VIEW v_login_list AS
SELECT lh.id, lh.logged_in_at, u.username, u.full_name, lh.is_success, lh.failure_reason, lh.ip_address
FROM login_history lh
JOIN users u ON u.id = lh.user_id
ORDER BY lh.logged_in_at DESC;

-- Feature 3: chat groups with member count / admin count / admin names (comma-separated)
CREATE VIEW v_chat_group_summary AS
SELECT g.id, g.name, g.created_at,
       COUNT(gm.user_id)                                  AS member_count,
       COUNT(gm.user_id) FILTER (WHERE gm.role = 'admin') AS admin_count,
       string_agg(u.username, ', ' ORDER BY u.username)
           FILTER (WHERE gm.role = 'admin')               AS admin_names
FROM chat_groups g
LEFT JOIN group_members gm ON gm.group_id = g.id
LEFT JOIN users u          ON u.id = gm.user_id
GROUP BY g.id;

-- Feature 4: spam report list (reported user & reporter)
CREATE VIEW v_spam_report_list AS
SELECT sr.id, sr.created_at, sr.reason, sr.status,
       ru.id AS reported_user_id, ru.username AS reported_username, ru.status AS reported_user_status,
       rp.username AS reporter_username
FROM spam_reports sr
JOIN users ru ON ru.id = sr.reported_user_id
JOIN users rp ON rp.id = sr.reporter_id;

-- Feature 7: users with direct friend count and extended friend count (friends of friends included)
--   direct_friend_count   : number of direct friends
--   extended_friend_count : number of distinct people (direct friends + friends of friends), excluding the user
CREATE VIEW v_user_friend_counts AS
WITH direct AS (
    SELECT user_id, COUNT(*) AS cnt FROM v_friend_edges GROUP BY user_id
),
reach AS (
    SELECT user_id, friend_id AS other_id FROM v_friend_edges
    UNION
    SELECT e1.user_id, e2.friend_id
    FROM v_friend_edges e1
    JOIN v_friend_edges e2 ON e2.user_id = e1.friend_id
    WHERE e2.friend_id <> e1.user_id
),
reach_cnt AS (
    SELECT user_id, COUNT(*) AS cnt FROM reach GROUP BY user_id
)
SELECT u.id AS user_id, u.username, u.full_name, u.created_at,
       COALESCE(d.cnt, 0)  AS direct_friend_count,
       COALESCE(rc.cnt, 0) AS extended_friend_count
FROM users u
LEFT JOIN direct d     ON d.user_id  = u.id
LEFT JOIN reach_cnt rc ON rc.user_id = u.id
WHERE u.deleted_at IS NULL;

-- Feature 5: new users registered within a time range
CREATE OR REPLACE FUNCTION fn_new_users(p_from TIMESTAMPTZ, p_to TIMESTAMPTZ)
RETURNS TABLE (user_id BIGINT, username VARCHAR, full_name VARCHAR, email VARCHAR, created_at TIMESTAMPTZ)
LANGUAGE sql STABLE AS $$
    SELECT u.id, u.username, u.full_name, u.email, u.created_at
    FROM users u
    WHERE u.deleted_at IS NULL
      AND u.created_at >= p_from AND u.created_at < p_to;
$$;

-- Feature 6: new user count per month for a given year (always returns all 12 months)
CREATE OR REPLACE FUNCTION fn_new_users_by_month(p_year INT)
RETURNS TABLE (month INT, new_user_count BIGINT)
LANGUAGE sql STABLE AS $$
    SELECT m.month,
           COUNT(u.id)
    FROM generate_series(1, 12) AS m(month)
    LEFT JOIN users u
           ON u.deleted_at IS NULL
          AND EXTRACT(YEAR  FROM u.created_at) = p_year
          AND EXTRACT(MONTH FROM u.created_at) = m.month
    GROUP BY m.month
    ORDER BY m.month;
$$;

-- Feature 8: active users within a time range
--   open_count   : number of times the app was opened
--   chat_people  : number of distinct people chatted with (1-1)
--   chat_groups  : number of distinct groups chatted in
CREATE OR REPLACE FUNCTION fn_active_users(p_from TIMESTAMPTZ, p_to TIMESTAMPTZ)
RETURNS TABLE (
    user_id BIGINT, username VARCHAR, full_name VARCHAR, created_at TIMESTAMPTZ,
    open_count BIGINT, chat_people BIGINT, chat_groups BIGINT
)
LANGUAGE sql STABLE AS $$
    WITH opens AS (
        SELECT l.user_id, COUNT(*) AS cnt
        FROM app_open_logs l
        WHERE l.opened_at >= p_from AND l.opened_at < p_to
        GROUP BY l.user_id
    ),
    direct_chat AS (  -- 1-1 chat partners (both sending and receiving directions)
        SELECT uid, COUNT(DISTINCT partner) AS cnt FROM (
            SELECT sender_id AS uid, recipient_id AS partner
            FROM messages
            WHERE recipient_id IS NOT NULL AND sent_at >= p_from AND sent_at < p_to
            UNION ALL
            SELECT recipient_id, sender_id
            FROM messages
            WHERE recipient_id IS NOT NULL AND sent_at >= p_from AND sent_at < p_to
        ) t GROUP BY uid
    ),
    group_chat AS (
        SELECT sender_id AS uid, COUNT(DISTINCT group_id) AS cnt
        FROM messages
        WHERE group_id IS NOT NULL AND sent_at >= p_from AND sent_at < p_to
        GROUP BY sender_id
    )
    SELECT u.id, u.username, u.full_name, u.created_at,
           COALESCE(o.cnt, 0), COALESCE(dc.cnt, 0), COALESCE(gc.cnt, 0)
    FROM users u
    LEFT JOIN opens       o  ON o.user_id  = u.id
    LEFT JOIN direct_chat dc ON dc.uid     = u.id
    LEFT JOIN group_chat  gc ON gc.uid     = u.id
    WHERE u.deleted_at IS NULL
      AND (o.cnt IS NOT NULL OR dc.cnt IS NOT NULL OR gc.cnt IS NOT NULL);
$$;

-- Feature 9: number of users who opened the app per month for a given year (all 12 months)
CREATE OR REPLACE FUNCTION fn_active_users_by_month(p_year INT)
RETURNS TABLE (month INT, active_user_count BIGINT)
LANGUAGE sql STABLE AS $$
    SELECT m.month,
           COUNT(DISTINCT l.user_id)
    FROM generate_series(1, 12) AS m(month)
    LEFT JOIN app_open_logs l
           ON EXTRACT(YEAR  FROM l.opened_at) = p_year
          AND EXTRACT(MONTH FROM l.opened_at) = m.month
    GROUP BY m.month
    ORDER BY m.month;
$$;

-- Dashboard: the 4 stat cards (single row)
--   total_users_growth_pct  : growth of total users over the last 30 days (%)
--   active_users_growth_pct : active users today vs. yesterday (%)
--   (growth is NULL when the previous value is 0, to avoid division by zero)
CREATE OR REPLACE FUNCTION fn_dashboard_stats()
RETURNS TABLE (
    total_users BIGINT, total_users_growth_pct NUMERIC,
    active_users_today BIGINT, active_users_growth_pct NUMERIC,
    total_groups BIGINT, pending_spam_reports BIGINT
)
LANGUAGE sql STABLE AS $$
    WITH u AS (
        SELECT COUNT(*) AS total,
               COUNT(*) FILTER (WHERE created_at < now() - interval '30 days') AS prev_total
        FROM users
        WHERE deleted_at IS NULL
    ),
    a AS (
        SELECT COUNT(DISTINCT user_id) FILTER (WHERE opened_at >= current_date
                                                 AND opened_at <  current_date + 1) AS cnt_today,
               COUNT(DISTINCT user_id) FILTER (WHERE opened_at >= current_date - 1
                                                 AND opened_at <  current_date)     AS cnt_yesterday
        FROM app_open_logs
        WHERE opened_at >= current_date - 1
    )
    SELECT u.total,
           ROUND((u.total - u.prev_total) * 100.0 / NULLIF(u.prev_total, 0), 1),
           a.cnt_today,
           ROUND((a.cnt_today - a.cnt_yesterday) * 100.0 / NULLIF(a.cnt_yesterday, 0), 1),
           (SELECT COUNT(*) FROM chat_groups),
           (SELECT COUNT(*) FROM spam_reports WHERE status = 'pending')
    FROM u, a;
$$;

-- =====================================================================
-- BASIC SEED DATA (Phase 1: 1 Admin + 6 Sample Users + starter data)
-- =====================================================================
-- Password hash format: PBKDF2$65536$<base64_salt>$<base64_hash> (PBKDF2WithHmacSHA256)
-- Demo credentials:
--   Admin : admin     / admin123
--   Users : an_nguyen / user123
--           binh_tran / user123
--           chau_le   / user123
--           dung_pham / user123
--           em_hoang  / user123
--           giang_vo  / user123
-- (Note: E2EE RSA key pairs are generated automatically on registration or first login)

INSERT INTO users (username, password_hash, full_name, address, date_of_birth, gender, email, status, is_admin, created_at)
VALUES
    ('admin',
     'PBKDF2$65536$BkiWl4qSE4fZcRU9fBzo5A==$UMUzOIwHKaWHPJON6HCRzR+k1KrkodM/m61iAX5qiQY=',
     'Quản trị viên Hệ thống', '227 Nguyễn Văn Cừ, Quận 5, TP.HCM', '1995-01-15', 'male',
     'admin@chatconnect.local', 'active', TRUE, '2025-10-01 08:00:00+07'),

    ('an_nguyen',
     'PBKDF2$65536$lrQOjdJUURGESlolYtTOXg==$NfhBYoBmIOkWFG8XAtxbbd2dPQteWUnBhfP7jPBtNw0=',
     'Nguyễn Văn An', 'Quận 1, TP.HCM', '2003-04-12', 'male',
     'an.nguyen@chatconnect.local', 'active', FALSE, '2025-11-10 09:30:00+07'),

    ('binh_tran',
     'PBKDF2$65536$/MbBTH4HbbM89wbk5mTQFA==$aa3y40FlKNg8mo7Pj+74gwVT8CXfYR0hszuRaa8g/Mk=',
     'Trần Thị Bình', 'Quận 3, TP.HCM', '2003-08-25', 'female',
     'binh.tran@chatconnect.local', 'active', FALSE, '2025-12-18 14:15:00+07'),

    ('chau_le',
     'PBKDF2$65536$2wI4cxO3qY554C5wRmmiyg==$jmOt2tbHyXd0Of1iuiv5Rq0daGKORs0C03bOeeYPfAs=',
     'Lê Minh Châu', 'Thành phố Thủ Đức, TP.HCM', '2002-11-03', 'female',
     'chau.le@chatconnect.local', 'active', FALSE, '2026-01-15 10:00:00+07'),

    ('dung_pham',
     'PBKDF2$65536$dd0QwYsBruNhFT3Ku705MA==$QRXMBvuam62nASn+xQszbgmtUIkugTRm51RuLnARIxA=',
     'Phạm Quốc Dũng', 'Quận Bình Thạnh, TP.HCM', '2003-02-19', 'male',
     'dung.pham@chatconnect.local', 'active', FALSE, '2026-02-20 16:45:00+07'),

    ('em_hoang',
     'PBKDF2$65536$k5HggX9tlSRoZmkwR2++PQ==$uNVa6r8aIgXzhPPYC96Ow6HhIlySN3zXiEhOMAHFkSM=',
     'Hoàng Thị Em', 'Quận 7, TP.HCM', '2004-06-30', 'female',
     'em.hoang@chatconnect.local', 'active', FALSE, '2026-03-08 11:20:00+07'),

    ('giang_vo',
     'PBKDF2$65536$sDns7pIEg/pZbENg5fJFpA==$CohhNwcLH8OD7EdrQliLFd0BCiUVlhn3qzAG1tCMoPc=',
     'Võ Trường Giang', 'Quận 10, TP.HCM', '2003-09-14', 'male',
     'giang.vo@chatconnect.local', 'active', FALSE, '2026-04-02 19:05:00+07');

-- Friendships (multi-hop network; always enforces user_id_1 < user_id_2)
INSERT INTO friendships (user_id_1, user_id_2)
SELECT LEAST(u1.id, u2.id), GREATEST(u1.id, u2.id)
FROM (VALUES
    ('an_nguyen', 'binh_tran'),
    ('an_nguyen', 'dung_pham'),
    ('binh_tran', 'chau_le'),
    ('chau_le',   'em_hoang'),
    ('dung_pham', 'em_hoang')
) AS pairs(a, b)
JOIN users u1 ON u1.username = pairs.a
JOIN users u2 ON u2.username = pairs.b;

-- Pending friend requests (for testing U7)
INSERT INTO friend_requests (sender_id, receiver_id, status)
SELECT s.id, r.id, 'pending'
FROM (VALUES
    ('giang_vo', 'an_nguyen'),
    ('em_hoang', 'an_nguyen')
) AS reqs(sender_uname, receiver_uname)
JOIN users s ON s.username = reqs.sender_uname
JOIN users r ON r.username = reqs.receiver_uname;

-- Sample chat groups & members
INSERT INTO chat_groups (name, created_by, is_encrypted)
VALUES
    ('Nhóm Đồ án Java',
     (SELECT id FROM users WHERE username = 'an_nguyen'), FALSE),
    ('CLB Lập trình HCMUS',
     (SELECT id FROM users WHERE username = 'binh_tran'), FALSE);

INSERT INTO group_members (group_id, user_id, role)
SELECT g.id, u.id, m.role::group_member_role
FROM (VALUES
    ('Nhóm Đồ án Java',    'an_nguyen', 'admin'),
    ('Nhóm Đồ án Java',    'binh_tran', 'member'),
    ('Nhóm Đồ án Java',    'dung_pham', 'member'),
    ('CLB Lập trình HCMUS','binh_tran', 'admin'),
    ('CLB Lập trình HCMUS','chau_le',   'admin'),
    ('CLB Lập trình HCMUS','an_nguyen', 'member'),
    ('CLB Lập trình HCMUS','em_hoang',  'member')
) AS m(gname, uname, role)
JOIN chat_groups g ON g.name = m.gname
JOIN users u       ON u.username = m.uname;

-- Sample 1-1 messages
INSERT INTO messages (sender_id, recipient_id, content, sent_at)
VALUES
    ((SELECT id FROM users WHERE username = 'an_nguyen'),
     (SELECT id FROM users WHERE username = 'binh_tran'),
     'Chào Bình, hôm nay cậu rảnh không mình trao đổi phần giao diện Swing nhé!',
     now() - interval '2 days'),
    ((SELECT id FROM users WHERE username = 'binh_tran'),
     (SELECT id FROM users WHERE username = 'an_nguyen'),
     'Chào An, tối nay 8h mình họp nhóm luôn cho tiện nha.',
     now() - interval '2 days' + interval '5 minutes'),
    ((SELECT id FROM users WHERE username = 'dung_pham'),
     (SELECT id FROM users WHERE username = 'an_nguyen'),
     'Mình vừa cập nhật xong script PostgreSQL rồi đó An ơi.',
     now() - interval '1 day');

-- Sample group messages
INSERT INTO messages (sender_id, group_id, content, sent_at)
VALUES
    ((SELECT id FROM users WHERE username = 'an_nguyen'),
     (SELECT id FROM chat_groups WHERE name = 'Nhóm Đồ án Java'),
     'Mọi người nhớ pull code mới nhất và chạy script/chat_app.sql trước khi test nhé!',
     now() - interval '1 day' + interval '2 hours'),
    ((SELECT id FROM users WHERE username = 'binh_tran'),
     (SELECT id FROM chat_groups WHERE name = 'Nhóm Đồ án Java'),
     'Ok An, mình đã chạy thử DB thành công không lỗi.',
     now() - interval '1 day' + interval '2 hours 10 minutes');

-- Sample login history & app open logs (linked for Admin A2, A8, A9, Dashboard)
INSERT INTO login_history (user_id, logged_in_at, is_success, failure_reason, ip_address)
VALUES
    ((SELECT id FROM users WHERE username = 'an_nguyen'), now() - interval '1 day',  TRUE,  NULL,             '127.0.0.1'),
    ((SELECT id FROM users WHERE username = 'binh_tran'), now() - interval '1 day',  TRUE,  NULL,             '127.0.0.1'),
    ((SELECT id FROM users WHERE username = 'chau_le'),   now() - interval '6 hours', FALSE, 'wrong_password', '127.0.0.1'),
    ((SELECT id FROM users WHERE username = 'chau_le'),   now() - interval '5 hours', TRUE,  NULL,             '127.0.0.1'),
    ((SELECT id FROM users WHERE username = 'an_nguyen'), now() - interval '1 hour',  TRUE,  NULL,             '127.0.0.1');

INSERT INTO app_open_logs (user_id, opened_at)
VALUES
    ((SELECT id FROM users WHERE username = 'an_nguyen'), now() - interval '1 day'),
    ((SELECT id FROM users WHERE username = 'binh_tran'), now() - interval '1 day'),
    ((SELECT id FROM users WHERE username = 'chau_le'),   now() - interval '5 hours'),
    ((SELECT id FROM users WHERE username = 'an_nguyen'), now() - interval '1 hour');

-- Sample spam reports (1 pending, 1 resolved)
INSERT INTO spam_reports (reporter_id, reported_user_id, category, reason, evidence, status, created_at)
VALUES
    ((SELECT id FROM users WHERE username = 'binh_tran'),
     (SELECT id FROM users WHERE username = 'giang_vo'),
     'Spam / Quảng cáo',
     'Gửi tin nhắn quảng cáo lặp lại nhiều lần dù chưa kết bạn.',
     'giang_vo: Nhận ưu đãi giảm giá 90% ngay hôm nay...',
     'pending',
     now() - interval '3 hours');


-- =====================================================================
-- ADDITIONAL REPORTING DEMO SEED (Admin <-> User integration, 2025-2026)
-- =====================================================================
-- TEST DATABASE ONLY. Adds 14 non-admin accounts, 3 unencrypted groups,
-- friendships, friend requests, login/app-open logs, messages and spam reports.
-- Accounts: ccdemo_01 through ccdemo_14; initial password: DemoSeed2026!
-- ccdemo_13 starts locked; the other accounts start active.
-- Reserved test emails use example.invalid; use your own test email for SMTP.
-- RSA keys are generated normally at first login, never fabricated here.
-- This block is also available as script/seed_admin_statistics.sql.
-- On an existing compatible database, execute ONLY that standalone seed file.
-- Re-running the complete bundle is a no-op; partial/name conflicts abort.
-- =====================================================================

BEGIN;
SET LOCAL search_path TO public;
SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';

CREATE TEMP TABLE cc_reporting_seed_users (
    seq INT PRIMARY KEY,
    username TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    full_name TEXT NOT NULL,
    address TEXT NOT NULL,
    date_of_birth DATE NOT NULL,
    gender gender_type NOT NULL,
    email TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    locked_at TIMESTAMPTZ,
    user_id BIGINT
) ON COMMIT DROP;

INSERT INTO cc_reporting_seed_users
    (seq, username, password_hash, full_name, address, date_of_birth, gender, email, created_at, locked_at)
VALUES
    (1, 'ccdemo_01', 'PBKDF2$65536$dVF5gcokPaRzGsJBeQm1Eg==$8K1n8gx4gDLMJ2bVvvKIY31t+aaEuCT+IrVGtFcRors=', 'Nguyễn Hoài An', 'Quận 1, TP.HCM', DATE '2003-04-10', 'male', 'ccdemo_01@example.invalid', TIMESTAMPTZ '2025-01-08 09:00:00+07', NULL),
    (2, 'ccdemo_02', 'PBKDF2$65536$4Ri6MAJEkHLAZWYeTtX04g==$ZcVQVuwN8NILk0EowAt4+ZIpGXWE8TKS7z+UNFTa60I=', 'Trần Minh Bình', 'Quận 3, TP.HCM', DATE '2002-08-25', 'male', 'ccdemo_02@example.invalid', TIMESTAMPTZ '2025-03-05 09:00:00+07', NULL),
    (3, 'ccdemo_03', 'PBKDF2$65536$2GQ/AJwgphK9hE9GXQAf8Q==$C3tw74t06xEB90CEitjZ81uz+0X0kcF2eGfmIzCH24c=', 'Lê Ngọc Chi', 'Thủ Đức, TP.HCM', DATE '2003-11-03', 'female', 'ccdemo_03@example.invalid', TIMESTAMPTZ '2025-03-12 09:00:00+07', NULL),
    (4, 'ccdemo_04', 'PBKDF2$65536$dIqX2nKxwwYwF6CSgHZUmw==$L9ZaluL8APYOgTMGClasDYz2tVAsl9B4Dc4GhNbRVOk=', 'Phạm Quốc Dũng', 'Bình Thạnh, TP.HCM', DATE '2003-02-19', 'male', 'ccdemo_04@example.invalid', TIMESTAMPTZ '2025-05-09 09:00:00+07', NULL),
    (5, 'ccdemo_05', 'PBKDF2$65536$5XT2ewD4rgzs+9rBD4/Z3w==$AZkKNalv0P+Ysd6q1ymLIMoyxamlxg0xNDQkxH10TaQ=', 'Hoàng Thảo Hà', 'Quận 7, TP.HCM', DATE '2004-06-30', 'female', 'ccdemo_05@example.invalid', TIMESTAMPTZ '2025-07-21 09:00:00+07', NULL),
    (6, 'ccdemo_06', 'PBKDF2$65536$BAzkP9gsRO8icC7OFv03vQ==$L5EM3EZ8NaaRiiVG9yC9+b6+vy8qSi64CisoO+z7xC8=', 'Võ Tuấn Khang', 'Quận 10, TP.HCM', DATE '2003-09-14', 'male', 'ccdemo_06@example.invalid', TIMESTAMPTZ '2025-09-04 09:00:00+07', NULL),
    (7, 'ccdemo_07', 'PBKDF2$65536$kNujLy3TYARFLPcFppD52g==$mex7ztKapBhvgTdhR5OO5RQ69HikdnqolXjnpuqblt8=', 'Đặng Thanh Lan', 'Quận 5, TP.HCM', DATE '2002-12-08', 'female', 'ccdemo_07@example.invalid', TIMESTAMPTZ '2025-12-02 09:00:00+07', NULL),
    (8, 'ccdemo_08', 'PBKDF2$65536$FF+7AEOkzWs4hpyUMKUx8g==$MqXKfdddqg/GCGLGuM26C9coQE0jdnh8hCqGPMU38hc=', 'Bùi Hữu Minh', 'Tân Bình, TP.HCM', DATE '2003-01-09', 'male', 'ccdemo_08@example.invalid', TIMESTAMPTZ '2026-01-10 09:00:00+07', NULL),
    (9, 'ccdemo_09', 'PBKDF2$65536$vNgJqpQzwiQ+c2PUc7EFFQ==$hn7cKBvMFNzIBHVhVlwVYcjKu5CV8yX38eSqmP+XxMM=', 'Ngô Thu Nga', 'Gò Vấp, TP.HCM', DATE '2004-05-18', 'female', 'ccdemo_09@example.invalid', TIMESTAMPTZ '2026-03-07 09:00:00+07', NULL),
    (10, 'ccdemo_10', 'PBKDF2$65536$cS+gcNwlYlU7RdN+Ywq3HQ==$xK+32LuTltmsikutvszEt7Kz2lacMqmHoEI2P6AqeO8=', 'Đỗ Gia Phúc', 'Quận 11, TP.HCM', DATE '2003-03-20', 'male', 'ccdemo_10@example.invalid', TIMESTAMPTZ '2026-04-03 09:00:00+07', NULL),
    (11, 'ccdemo_11', 'PBKDF2$65536$eS+ttxuw3cGQiIUxuFpKrQ==$rbL9LXb0zeABOBECjcWDnauFAKw3OkgwWyFypH0w80Q=', 'Phan Bảo Quỳnh', 'Bình Tân, TP.HCM', DATE '2004-10-27', 'female', 'ccdemo_11@example.invalid', TIMESTAMPTZ '2026-04-25 09:00:00+07', NULL),
    (12, 'ccdemo_12', 'PBKDF2$65536$crwT/tCdI+1v88U9u70GNA==$5Dn7o63ulls9UH/G1HA4wb6yOekYNcKAo0RWQ9LylD4=', 'Hồ Thanh Tùng', 'Quận 6, TP.HCM', DATE '2003-07-16', 'male', 'ccdemo_12@example.invalid', TIMESTAMPTZ '2026-06-18 09:00:00+07', NULL),
    (13, 'ccdemo_13', 'PBKDF2$65536$ygvxH4NUFzJ8vjnOMFLfzQ==$RYwnC6daApOM29Re/8qOJlSJ7yoStLb6pdIEFkmixGk=', 'Vũ Khánh Vy', 'Phú Nhuận, TP.HCM', DATE '2004-02-11', 'female', 'ccdemo_13@example.invalid', TIMESTAMPTZ '2026-09-16 09:00:00+07', TIMESTAMPTZ '2026-11-02 10:00:00+07'),
    (14, 'ccdemo_14', 'PBKDF2$65536$tYSbtIIvxrrDRppVy1Gj1w==$XqmmtjgEIPEckzqpItaEum9AcUqBIq8cUK4LS6q6tSc=', 'Trương Hải Yến', 'Quận 8, TP.HCM', DATE '2003-12-28', 'female', 'ccdemo_14@example.invalid', TIMESTAMPTZ '2026-12-01 09:00:00+07', NULL);

CREATE TEMP TABLE cc_reporting_seed_groups (
    seq INT PRIMARY KEY,
    name TEXT NOT NULL,
    creator_seq INT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    group_id BIGINT
) ON COMMIT DROP;

INSERT INTO cc_reporting_seed_groups (seq, name, creator_seq, created_at)
VALUES
    (1, '[DEMO] Nhóm học Java 2025', 1,  '2025-06-01 10:00:00+07'),
    (2, '[DEMO] Nhóm kiểm thử 2026', 8,  '2026-05-10 10:00:00+07'),
    (3, '[DEMO] Dự án cuối kỳ',      12, '2026-12-03 10:00:00+07');

DO $reporting_seed$
DECLARE
    matched_users INT;
    matched_groups INT;
BEGIN
    -- Serialize this seed bundle; the lock is released at transaction end.
    PERFORM pg_advisory_xact_lock(20251218, 20261218);

    -- Protect existing accounts (including soft-deleted ones) and groups.
    -- A complete existing bundle is skipped, never reset or overwritten.
    IF EXISTS (
        SELECT 1 FROM users u
        JOIN cc_reporting_seed_users s
          ON lower(u.username) = lower(s.username)
          OR lower(u.email) = lower(s.email)
    ) OR EXISTS (
        SELECT 1 FROM chat_groups g
        JOIN cc_reporting_seed_groups s ON g.name = s.name
    ) THEN
        SELECT COUNT(*) INTO matched_users
        FROM cc_reporting_seed_users s
        WHERE EXISTS (
            SELECT 1 FROM users u
            WHERE lower(u.username) = lower(s.username)
              AND lower(u.email) = lower(s.email)
        );

        SELECT COUNT(*) INTO matched_groups
        FROM cc_reporting_seed_groups s
        JOIN cc_reporting_seed_users creator ON creator.seq = s.creator_seq
        WHERE EXISTS (
            SELECT 1 FROM chat_groups g
            JOIN users u ON u.id = g.created_by
            WHERE g.name = s.name AND lower(u.username) = lower(creator.username)
        );

        IF matched_users = 14 AND matched_groups = 3 THEN
            RAISE NOTICE 'Reporting demo seed already exists. No rows inserted or changed.';
            RETURN;
        END IF;

        RAISE EXCEPTION 'Existing reporting demo names/emails conflict (users %, groups %). Nothing changed.',
            matched_users, matched_groups;
    END IF;

    -- 14 additional users: 7 registered in 2025, 7 in 2026.
    -- Unique salted PBKDF2 hashes match the Java PasswordUtil format.
    INSERT INTO users
        (username, password_hash, full_name, address, date_of_birth, gender,
         email, status, is_admin, created_at, updated_at, locked_at)
    SELECT username, password_hash, full_name, address, date_of_birth, gender,
           email,
           CASE WHEN locked_at IS NULL THEN 'active'::account_status ELSE 'locked'::account_status END,
           FALSE, created_at, COALESCE(locked_at, created_at), locked_at
    FROM cc_reporting_seed_users
    ORDER BY seq;

    UPDATE cc_reporting_seed_users s
    SET user_id = u.id
    FROM users u
    WHERE u.username = s.username AND u.email = s.email AND u.deleted_at IS NULL;

    -- A--B--C--D is deliberately separate from the other friendship network.
    -- ccdemo_01: 1 direct friend, 2 distinct users within two hops.
    -- ccdemo_02: 2 direct friends, 3 distinct users within two hops.
    INSERT INTO friendships (user_id_1, user_id_2, created_at)
    SELECT LEAST(a.user_id, b.user_id), GREATEST(a.user_id, b.user_id),
           GREATEST(a.created_at, b.created_at) + interval '1 day'
    FROM (VALUES
        (1,2), (2,3), (3,4),
        (5,6), (5,7), (6,8), (7,9), (8,9),
        (9,10), (10,11), (11,12), (12,13)
    ) AS pairs(a_seq, b_seq)
    JOIN cc_reporting_seed_users a ON a.seq = pairs.a_seq
    JOIN cc_reporting_seed_users b ON b.seq = pairs.b_seq;

    -- Extra incoming requests for the User friend-request workflow.
    INSERT INTO friend_requests (sender_id, receiver_id, status, created_at)
    SELECT a.user_id, b.user_id, 'pending',
           GREATEST(a.created_at, b.created_at) + interval '2 days'
    FROM (VALUES (14,1), (13,2), (4,5)) AS pairs(a_seq, b_seq)
    JOIN cc_reporting_seed_users a ON a.seq = pairs.a_seq
    JOIN cc_reporting_seed_users b ON b.seq = pairs.b_seq
    WHERE a.locked_at IS NULL OR GREATEST(a.created_at, b.created_at) + interval '2 days' < a.locked_at;

    -- Three ordinary groups, with one or two admins per group.
    -- For authentic E2EE testing, create an encrypted group from the User UI.
    INSERT INTO chat_groups (name, created_by, is_encrypted, created_at)
    SELECT g.name, u.user_id, FALSE, g.created_at
    FROM cc_reporting_seed_groups g
    JOIN cc_reporting_seed_users u ON u.seq = g.creator_seq
    ORDER BY g.seq;

    UPDATE cc_reporting_seed_groups s
    SET group_id = g.id
    FROM chat_groups g
    JOIN cc_reporting_seed_users u ON u.user_id = g.created_by
    WHERE g.name = s.name AND u.seq = s.creator_seq;

    INSERT INTO group_members (group_id, user_id, role, joined_at)
    SELECT g.group_id, u.user_id, m.role::group_member_role, GREATEST(g.created_at, u.created_at)
    FROM (VALUES
        (1,1,'admin'),  (1,2,'member'), (1,3,'member'), (1,4,'member'),
        (2,8,'admin'),  (2,9,'admin'),  (2,10,'member'), (2,11,'member'), (2,13,'member'),
        (3,12,'admin'), (3,14,'member'), (3,1,'member')
    ) AS m(group_seq, user_seq, role)
    JOIN cc_reporting_seed_groups g ON g.seq = m.group_seq
    JOIN cc_reporting_seed_users u ON u.seq = m.user_seq;

    -- Historical direct messages: both directions and different partners.
    INSERT INTO messages (sender_id, recipient_id, content, is_encrypted, sent_at)
    SELECT a.user_id, b.user_id, m.content, FALSE, m.sent_at
    FROM (VALUES
        (1,2, '[DEMO] An: Bình ơi, mình ôn Java cùng nhé.', TIMESTAMPTZ '2025-03-20 09:00:00+07'),
        (2,1, '[DEMO] Bình: Đồng ý! Hẹn cuối tuần.', TIMESTAMPTZ '2025-03-20 09:05:00+07'),
        (2,3, '[DEMO] Bình: Chi có tài liệu SQL không?', TIMESTAMPTZ '2025-04-12 14:00:00+07'),
        (3,2, '[DEMO] Chi: Mình gửi bản ghi chú rồi.', TIMESTAMPTZ '2025-04-12 14:05:00+07'),
        (3,4, '[DEMO] Chi: Dũng kiểm tra chức năng chat nhé.', TIMESTAMPTZ '2025-06-18 16:00:00+07'),
        (5,6, '[DEMO] Hà: Khang đã làm xong bài chưa?', TIMESTAMPTZ '2025-10-08 11:00:00+07'),
        (5,7, '[DEMO] Hà: Lan gửi mình lịch học nhé.', TIMESTAMPTZ '2025-12-12 10:00:00+07'),
        (6,8, '[DEMO] Khang: Minh thử màn hình đăng nhập nhé.', TIMESTAMPTZ '2026-02-14 15:00:00+07'),
        (8,9, '[DEMO] Minh: Mình vừa kiểm tra biểu đồ.', TIMESTAMPTZ '2026-03-20 09:00:00+07'),
        (9,10,'[DEMO] Nga: Phúc thử bộ lọc email.', TIMESTAMPTZ '2026-05-18 13:15:00+07'),
        (10,11,'[DEMO] Phúc: Quỳnh kiểm tra truy vấn này.', TIMESTAMPTZ '2026-06-01 15:30:00+07'),
        (11,12,'[DEMO] Quỳnh: Tùng chạy lại chương trình đi.', TIMESTAMPTZ '2026-08-12 16:00:00+07'),
        (12,13,'[DEMO] Tùng: Vy kiểm thử phần thống kê nhé.', TIMESTAMPTZ '2026-10-15 10:00:00+07'),
        (14,1, '[DEMO] Yến: Chào An, mình mới tham gia.', TIMESTAMPTZ '2026-12-10 09:00:00+07'),
        (1,14, '[DEMO] An: Chào mừng bạn!', TIMESTAMPTZ '2026-12-10 09:02:00+07')
    ) AS m(sender_seq, recipient_seq, content, sent_at)
    JOIN cc_reporting_seed_users a ON a.seq = m.sender_seq
    JOIN cc_reporting_seed_users b ON b.seq = m.recipient_seq;

    -- Group messages are all sent by actual members of their groups.
    INSERT INTO messages (sender_id, group_id, content, is_encrypted, sent_at)
    SELECT u.user_id, g.group_id, m.content, FALSE, m.sent_at
    FROM (VALUES
        (1,1, '[DEMO] Nhóm Java: Chào các bạn!', TIMESTAMPTZ '2025-06-02 09:00:00+07'),
        (1,2, '[DEMO] Bình: Mình đã chạy được Java Swing.', TIMESTAMPTZ '2025-06-02 09:06:00+07'),
        (1,3, '[DEMO] Chi: Mình sẽ chuẩn bị bài SQL.', TIMESTAMPTZ '2025-09-10 14:00:00+07'),
        (1,4, '[DEMO] Dũng: Cuối tuần chúng ta kiểm thử nhé.', TIMESTAMPTZ '2025-12-05 17:00:00+07'),
        (2,8, '[DEMO] Minh: Bắt đầu kiểm thử Admin.', TIMESTAMPTZ '2026-05-12 09:00:00+07'),
        (2,9, '[DEMO] Nga: Bộ lọc đã hoạt động.', TIMESTAMPTZ '2026-05-12 09:03:00+07'),
        (2,10,'[DEMO] Phúc: Mình thử tìm kiếm tin nhắn.', TIMESTAMPTZ '2026-07-08 13:00:00+07'),
        (2,11,'[DEMO] Quỳnh: Mình có kết quả kiểm thử.', TIMESTAMPTZ '2026-10-18 16:00:00+07'),
        (3,12,'[DEMO] Tùng: Tổng hợp báo cáo nhé.', TIMESTAMPTZ '2026-12-05 09:00:00+07'),
        (3,14,'[DEMO] Yến: Mình đã chuẩn bị dữ liệu.', TIMESTAMPTZ '2026-12-05 09:10:00+07'),
        (3,1, '[DEMO] An: Mình sẽ kiểm tra lại Dashboard.', TIMESTAMPTZ '2026-12-12 11:00:00+07')
    ) AS m(group_seq, sender_seq, content, sent_at)
    JOIN cc_reporting_seed_groups g ON g.seq = m.group_seq
    JOIN cc_reporting_seed_users u ON u.seq = m.sender_seq
    JOIN group_members gm ON gm.group_id = g.group_id AND gm.user_id = u.user_id;

    -- A few recent messages let the activity dashboard show a useful date range.
    INSERT INTO messages (sender_id, recipient_id, content, is_encrypted, sent_at)
    SELECT a.user_id, b.user_id, '[DEMO] Kiểm thử hoạt động gần đây.', FALSE, now() - interval '3 hours'
    FROM cc_reporting_seed_users a
    JOIN cc_reporting_seed_users b ON b.seq = 2
    WHERE a.seq = 1 AND GREATEST(a.created_at, b.created_at) <= now() - interval '3 hours';

    INSERT INTO messages (sender_id, group_id, content, is_encrypted, sent_at)
    SELECT u.user_id, g.group_id, '[DEMO] Tin nhắn nhóm gần đây để kiểm tra thống kê.', FALSE, now() - interval '2 hours'
    FROM cc_reporting_seed_users u
    JOIN cc_reporting_seed_groups g ON g.seq = 1
    JOIN group_members gm ON gm.group_id = g.group_id AND gm.user_id = u.user_id
    WHERE u.seq = 1 AND gm.joined_at <= now() - interval '2 hours';

    -- Monthly successful logins and matching app-open events.
    -- Multiple events for selected users in the same month demonstrate that
    -- fn_active_users_by_month counts distinct user IDs, not number of opens.
    CREATE TEMP TABLE cc_reporting_seed_opens (
        seq INT NOT NULL, opened_at TIMESTAMPTZ NOT NULL,
        PRIMARY KEY (seq, opened_at)
    ) ON COMMIT DROP;

    INSERT INTO cc_reporting_seed_opens (seq, opened_at)
    SELECT u.seq, (m.month_start + interval '14 days 9 hours' + slot.offset_hours * interval '1 hour')
                     AT TIME ZONE 'Asia/Ho_Chi_Minh'
    FROM cc_reporting_seed_users u
    CROSS JOIN generate_series(timestamp '2025-01-01', timestamp '2026-12-01', interval '1 month') AS m(month_start)
    CROSS JOIN (VALUES (0), (8)) AS slot(offset_hours)
    WHERE EXTRACT(YEAR FROM m.month_start) IN (2025, 2026)
      AND (u.seq + EXTRACT(MONTH FROM m.month_start)::INT
                 + (EXTRACT(YEAR FROM m.month_start)::INT - 2025) * 12) % 4 <> 0
      AND (slot.offset_hours = 0 OR u.seq % 3 = 1)
      AND (m.month_start + interval '14 days 9 hours' + slot.offset_hours * interval '1 hour')
             AT TIME ZONE 'Asia/Ho_Chi_Minh' >= u.created_at
      AND (u.locked_at IS NULL OR
           (m.month_start + interval '14 days 9 hours' + slot.offset_hours * interval '1 hour')
             AT TIME ZONE 'Asia/Ho_Chi_Minh' < u.locked_at);

    -- Recent events: distinct users on today/yesterday, with repeat opens.
    INSERT INTO cc_reporting_seed_opens (seq, opened_at)
    SELECT u.seq, e.opened_at
    FROM (VALUES
        (1, current_date::TIMESTAMPTZ),
        (8, current_date::TIMESTAMPTZ),
        (14,current_date::TIMESTAMPTZ),
        (1, now()),
        (1, (current_date - 1)::TIMESTAMPTZ),
        (2, (current_date - 1)::TIMESTAMPTZ)
    ) AS e(user_seq, opened_at)
    JOIN cc_reporting_seed_users u ON u.seq = e.user_seq
    WHERE e.opened_at >= u.created_at
      AND (u.locked_at IS NULL OR e.opened_at < u.locked_at)
    ON CONFLICT (seq, opened_at) DO NOTHING;

    INSERT INTO app_open_logs (user_id, opened_at)
    SELECT u.user_id, o.opened_at
    FROM cc_reporting_seed_opens o
    JOIN cc_reporting_seed_users u ON u.seq = o.seq;

    INSERT INTO login_history (user_id, logged_in_at, is_success, failure_reason, ip_address, user_agent)
    SELECT u.user_id, o.opened_at, TRUE, NULL, '127.0.0.1'::INET, 'ChatConnect demo seed'
    FROM cc_reporting_seed_opens o
    JOIN cc_reporting_seed_users u ON u.seq = o.seq;

    -- Failed logins must not increase app-open statistics.
    INSERT INTO login_history (user_id, logged_in_at, is_success, failure_reason, ip_address, user_agent)
    SELECT u.user_id, e.logged_in_at, FALSE, e.reason, '127.0.0.1'::INET, 'ChatConnect demo seed'
    FROM (VALUES
        (1, TIMESTAMPTZ '2025-03-20 08:50:00+07', 'wrong_password'),
        (6, TIMESTAMPTZ '2025-10-03 08:00:00+07', 'wrong_password'),
        (10,TIMESTAMPTZ '2026-05-20 14:00:00+07', 'wrong_password'),
        (13,TIMESTAMPTZ '2026-11-03 09:00:00+07', 'account_locked'),
        (14,TIMESTAMPTZ '2026-12-10 08:00:00+07', 'wrong_password')
    ) AS e(user_seq, logged_in_at, reason)
    JOIN cc_reporting_seed_users u ON u.seq = e.user_seq;

    -- Synthetic reports across both years with all three review statuses.
    INSERT INTO spam_reports
        (reporter_id, reported_user_id, category, reason, evidence, status, created_at, handled_at)
    SELECT a.user_id, b.user_id, r.category, r.reason, '[DEMO] Bằng chứng giả lập.',
           r.status::spam_status, r.created_at,
           CASE WHEN r.status = 'pending' THEN NULL ELSE r.created_at + interval '1 hour' END
    FROM (VALUES
        (2,3, 'Spam / Quảng cáo', '[DEMO] Báo cáo thử tháng 4/2025.', 'pending', TIMESTAMPTZ '2025-04-20 10:00:00+07'),
        (4,5, 'Spam / Quảng cáo', '[DEMO] Báo cáo đã xử lý tháng 8/2025.', 'resolved', TIMESTAMPTZ '2025-08-23 11:00:00+07'),
        (8,9, 'Quấy rối', '[DEMO] Báo cáo thử tháng 3/2026.', 'pending', TIMESTAMPTZ '2026-03-20 13:00:00+07'),
        (9,10,'Khác', '[DEMO] Báo cáo bị bỏ qua.', 'dismissed', TIMESTAMPTZ '2026-05-18 14:00:00+07'),
        (12,13,'Spam / Quảng cáo', '[DEMO] Báo cáo đã xử lý; tài khoản mẫu bị khóa.', 'resolved', TIMESTAMPTZ '2026-11-02 09:00:00+07'),
        (1,14,'Spam / Quảng cáo', '[DEMO] Báo cáo thử tháng 12/2026.', 'pending', TIMESTAMPTZ '2026-12-12 14:00:00+07'),
        (9,11,'Spam / Quảng cáo', '[DEMO] Báo cáo gần đây để thử bộ lọc.', 'pending', now() - interval '2 hours')
    ) AS r(reporter_seq, reported_seq, category, reason, status, created_at)
    JOIN cc_reporting_seed_users a ON a.seq = r.reporter_seq
    JOIN cc_reporting_seed_users b ON b.seq = r.reported_seq
    WHERE r.created_at >= GREATEST(a.created_at, b.created_at);

    RAISE NOTICE 'Reporting demo seed inserted: 14 users, 3 groups, friendship graph, activity logs, messages and spam reports.';
END;
$reporting_seed$;

COMMIT;
