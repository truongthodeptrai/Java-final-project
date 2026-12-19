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
