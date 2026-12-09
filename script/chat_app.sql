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
