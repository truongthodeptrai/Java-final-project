package user.dao;

import common.DBConnection;
import user.ChatDataModels;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Lớp truy xuất cơ sở dữ liệu (DAO) cho nghiệp vụ Tin nhắn, Hội thoại 1-1 & nhóm,
 * Xóa tin nhắn per-user ({@code conversation_clears}, {@code message_deletions})
 * và Tìm kiếm tin nhắn tiếng Việt không dấu (U11a–U11g).
 *
 * <p>Quy chuẩn bắt buộc:
 * <ul>
 *   <li>100% truy vấn sử dụng {@link PreparedStatement} chống SQL Injection.</li>
 *   <li>Không bao giờ {@code DELETE} cứng bảng {@code messages}; xóa lịch sử dùng
 *       {@code conversation_clears} (U11d) và xóa 1/nhiều tin dùng {@code message_deletions} (U11e).</li>
 *   <li>Tìm kiếm nội dung tin nhắn dùng {@code f_unaccent(lower(...))} hỗ trợ tiếng Việt có dấu và không dấu.</li>
 * </ul>
 */
public class MessageDAO {

    private static final DateTimeFormatter TIME_HM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE_DM = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter DATE_DMY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATE_DM_HM = DateTimeFormatter.ofPattern("dd/MM HH:mm");
    private static final DateTimeFormatter DATE_DMY_HM = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final int MAX_GLOBAL_SEARCH_RESULTS = 100;

    // =========================================================================
    // 1. Nạp danh sách hội thoại thật của người dùng (1-1 + Nhóm)
    // =========================================================================

    /**
     * Tải toàn bộ danh sách hội thoại 1-1 và nhóm chat thật của {@code currentUserId}
     * kèm tin nhắn cuối cùng còn hiển thị (đã lọc theo {@code conversation_clears}
     * và {@code message_deletions}), sắp xếp mới nhất lên trên.
     */
    public List<ChatDataModels.Conversation> getUserConversations(long currentUserId, Set<Long> onlineUserIds)
            throws SQLException {
        if (currentUserId <= 0) {
            return Collections.emptyList();
        }
        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();
        List<ChatDataModels.Conversation> result = new ArrayList<>();

        try (Connection conn = DBConnection.getConnection()) {
            result.addAll(loadDirectConversations(conn, currentUserId, onlineSet));
            result.addAll(loadGroupConversations(conn, currentUserId, onlineSet));
        }

        result.sort((a, b) -> {
            Timestamp ta = a.getLastActivityAt();
            Timestamp tb = b.getLastActivityAt();
            if (ta == null && tb == null) {
                return a.getTitle().compareToIgnoreCase(b.getTitle());
            }
            if (ta == null) return 1;
            if (tb == null) return -1;
            return tb.compareTo(ta);
        });
        return result;
    }

    private List<ChatDataModels.Conversation> loadDirectConversations(
            Connection conn, long currentUserId, Set<Long> onlineSet) throws SQLException {
        String sql = "WITH direct_partners AS ( "
                + "    SELECT partner_id, MAX(sent_at) AS any_last_at "
                + "    FROM ( "
                + "        SELECT CASE WHEN m.sender_id = ? THEN m.recipient_id ELSE m.sender_id END AS partner_id, "
                + "               m.sent_at "
                + "        FROM messages m "
                + "        WHERE m.group_id IS NULL "
                + "          AND m.recipient_id IS NOT NULL "
                + "          AND (m.sender_id = ? OR m.recipient_id = ?) "
                + "    ) raw_pairs "
                + "    GROUP BY partner_id "
                + ") "
                + "SELECT u.id AS partner_id, u.username, u.full_name, u.email, u.address, "
                + "       lm.id AS last_msg_id, lm.sender_id AS last_sender_id, "
                + "       lm.content AS last_content, lm.is_encrypted AS last_encrypted, "
                + "       lm.sent_at AS last_sent_at, "
                + "       COALESCE(lm.sent_at, cc.cleared_at, dp.any_last_at) AS sort_at "
                + "FROM direct_partners dp "
                + "JOIN users u ON u.id = dp.partner_id AND u.deleted_at IS NULL "
                + "LEFT JOIN conversation_clears cc ON cc.user_id = ? AND cc.partner_id = dp.partner_id "
                + "LEFT JOIN LATERAL ( "
                + "    SELECT m.id, m.sender_id, m.content, m.is_encrypted, m.sent_at "
                + "    FROM messages m "
                + "    WHERE m.group_id IS NULL "
                + "      AND ((m.sender_id = ? AND m.recipient_id = dp.partner_id) "
                + "           OR (m.sender_id = dp.partner_id AND m.recipient_id = ?)) "
                + "      AND (cc.cleared_at IS NULL OR m.sent_at > cc.cleared_at) "
                + "      AND NOT EXISTS ( "
                + "          SELECT 1 FROM message_deletions md "
                + "          WHERE md.message_id = m.id AND md.user_id = ? "
                + "      ) "
                + "    ORDER BY m.sent_at DESC, m.id DESC "
                + "    LIMIT 1 "
                + ") lm ON TRUE "
                + "ORDER BY sort_at DESC NULLS LAST";

        List<ChatDataModels.Conversation> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, currentUserId);
            ps.setLong(2, currentUserId);
            ps.setLong(3, currentUserId);
            ps.setLong(4, currentUserId);
            ps.setLong(5, currentUserId);
            ps.setLong(6, currentUserId);
            ps.setLong(7, currentUserId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long partnerId = rs.getLong("partner_id");
                    String username = rs.getString("username");
                    String fullName = rs.getString("full_name");
                    String email = rs.getString("email");
                    String address = rs.getString("address");

                    long lastMsgId = rs.getLong("last_msg_id");
                    boolean hasLastMsg = !rs.wasNull() && lastMsgId > 0;
                    long lastSenderId = rs.getLong("last_sender_id");
                    String lastContent = rs.getString("last_content");
                    boolean lastEncrypted = rs.getBoolean("last_encrypted");
                    Timestamp lastSentAt = rs.getTimestamp("last_sent_at");
                    Timestamp sortAt = rs.getTimestamp("sort_at");

                    String preview;
                    String timeLabel;
                    if (hasLastMsg) {
                        String body = lastEncrypted ? "[Tin nhắn được mã hóa]" : safeString(lastContent);
                        preview = (lastSenderId == currentUserId ? "Bạn: " : "") + body;
                        timeLabel = formatConversationTime(lastSentAt);
                    } else {
                        preview = "(Chưa có tin nhắn)";
                        timeLabel = "";
                    }

                    String displayName = (fullName != null && !fullName.isBlank()) ? fullName : username;
                    ChatDataModels.Conversation conv = new ChatDataModels.Conversation(
                            ChatDataModels.Conversation.directKey(partnerId),
                            displayName,
                            "@" + safeString(username),
                            preview,
                            timeLabel,
                            0,
                            false,
                            onlineSet.contains(partnerId),
                            false
                    );
                    conv.setDbId(partnerId);
                    conv.setPartnerId(partnerId);
                    conv.setPartnerUsername(username);
                    conv.setEmail(email);
                    conv.setAddress(address);
                    conv.setLastActivityAt(sortAt);
                    list.add(conv);
                }
            }
        }
        return list;
    }

    private List<ChatDataModels.Conversation> loadGroupConversations(
            Connection conn, long currentUserId, Set<Long> onlineSet) throws SQLException {
        String sql = "SELECT g.id AS group_id, g.name AS group_name, g.is_encrypted, g.created_at, "
                + "       lm.id AS last_msg_id, lm.sender_id AS last_sender_id, "
                + "       s.full_name AS last_sender_name, s.username AS last_sender_username, "
                + "       lm.content AS last_content, lm.is_encrypted AS last_msg_encrypted, "
                + "       lm.sent_at AS last_sent_at, "
                + "       COALESCE(lm.sent_at, cc.cleared_at, g.created_at) AS sort_at "
                + "FROM group_members gm "
                + "JOIN chat_groups g ON g.id = gm.group_id "
                + "LEFT JOIN conversation_clears cc ON cc.user_id = ? AND cc.group_id = g.id "
                + "LEFT JOIN LATERAL ( "
                + "    SELECT m.id, m.sender_id, m.content, m.is_encrypted, m.sent_at "
                + "    FROM messages m "
                + "    WHERE m.group_id = g.id "
                + "      AND (cc.cleared_at IS NULL OR m.sent_at > cc.cleared_at) "
                + "      AND NOT EXISTS ( "
                + "          SELECT 1 FROM message_deletions md "
                + "          WHERE md.message_id = m.id AND md.user_id = ? "
                + "      ) "
                + "    ORDER BY m.sent_at DESC, m.id DESC "
                + "    LIMIT 1 "
                + ") lm ON TRUE "
                + "LEFT JOIN users s ON s.id = lm.sender_id "
                + "WHERE gm.user_id = ? "
                + "ORDER BY sort_at DESC NULLS LAST";

        List<ChatDataModels.Conversation> list = new ArrayList<>();
        Map<Long, ChatDataModels.Conversation> groupMap = new HashMap<>();

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, currentUserId);
            ps.setLong(2, currentUserId);
            ps.setLong(3, currentUserId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long groupId = rs.getLong("group_id");
                    String groupName = rs.getString("group_name");
                    boolean groupEncrypted = rs.getBoolean("is_encrypted");

                    long lastMsgId = rs.getLong("last_msg_id");
                    boolean hasLastMsg = !rs.wasNull() && lastMsgId > 0;
                    long lastSenderId = rs.getLong("last_sender_id");
                    String lastSenderName = rs.getString("last_sender_name");
                    String lastSenderUsername = rs.getString("last_sender_username");
                    String lastContent = rs.getString("last_content");
                    boolean lastMsgEncrypted = rs.getBoolean("last_msg_encrypted");
                    Timestamp lastSentAt = rs.getTimestamp("last_sent_at");
                    Timestamp sortAt = rs.getTimestamp("sort_at");

                    String preview;
                    String timeLabel;
                    if (hasLastMsg) {
                        String body = lastMsgEncrypted ? "[Tin nhắn được mã hóa]" : safeString(lastContent);
                        String prefix;
                        if (lastSenderId == currentUserId) {
                            prefix = "Bạn: ";
                        } else {
                            String senderLabel = (lastSenderName != null && !lastSenderName.isBlank())
                                    ? lastSenderName : safeString(lastSenderUsername);
                            prefix = senderLabel.isEmpty() ? "" : senderLabel + ": ";
                        }
                        preview = prefix + body;
                        timeLabel = formatConversationTime(lastSentAt);
                    } else {
                        preview = "(Chưa có tin nhắn)";
                        timeLabel = "";
                    }

                    ChatDataModels.Conversation conv = new ChatDataModels.Conversation(
                            ChatDataModels.Conversation.groupKey(groupId),
                            groupName,
                            "Nhóm chat",
                            preview,
                            timeLabel,
                            0,
                            true,
                            true,
                            groupEncrypted
                    );
                    conv.setDbId(groupId);
                    conv.setGroupId(groupId);
                    conv.setLastActivityAt(sortAt);
                    list.add(conv);
                    groupMap.put(groupId, conv);
                }
            }
        }

        if (!groupMap.isEmpty()) {
            loadMembersForGroups(conn, groupMap, onlineSet);
        }

        return list;
    }

    private void loadMembersForGroups(
            Connection conn,
            Map<Long, ChatDataModels.Conversation> groupMap,
            Set<Long> onlineSet) throws SQLException {
        StringBuilder placeholders = new StringBuilder();
        List<Long> groupIds = new ArrayList<>(groupMap.keySet());
        for (int i = 0; i < groupIds.size(); i++) {
            if (i > 0) placeholders.append(", ");
            placeholders.append('?');
        }

        String sql = "SELECT gm.group_id, u.id AS user_id, u.username, u.full_name, gm.role::text AS role "
                + "FROM group_members gm "
                + "JOIN users u ON u.id = gm.user_id "
                + "WHERE u.deleted_at IS NULL "
                + "  AND gm.group_id IN (" + placeholders + ") "
                + "ORDER BY gm.group_id, CASE WHEN gm.role = 'admin' THEN 0 ELSE 1 END, "
                + "         u.first_name COLLATE \"vi_icu\", u.username";

        Map<Long, List<ChatDataModels.GroupMember>> membersByGroup = new HashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < groupIds.size(); i++) {
                ps.setLong(i + 1, groupIds.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long gid = rs.getLong("group_id");
                    long uid = rs.getLong("user_id");
                    String username = rs.getString("username");
                    String fullName = rs.getString("full_name");
                    boolean isAdmin = "admin".equalsIgnoreCase(rs.getString("role"));
                    String displayName = (fullName != null && !fullName.isBlank()) ? fullName : username;

                    membersByGroup.computeIfAbsent(gid, k -> new ArrayList<>())
                            .add(new ChatDataModels.GroupMember(uid, username, displayName, isAdmin, onlineSet.contains(uid)));
                }
            }
        }

        for (Map.Entry<Long, ChatDataModels.Conversation> entry : groupMap.entrySet()) {
            List<ChatDataModels.GroupMember> members = membersByGroup.getOrDefault(entry.getKey(), Collections.emptyList());
            entry.getValue().setGroupMembers(members);
        }
    }

    /**
     * Tải thông tin cơ bản của đối phương để khởi tạo một cuộc hội thoại 1-1 mới
     * (ví dụ khi nhận tin nhắn realtime từ người chưa nằm trong danh sách hiện tại).
     */
    public ChatDataModels.Conversation getDirectConversationMeta(
            long partnerId, Set<Long> onlineUserIds) throws SQLException {
        if (partnerId <= 0) {
            return null;
        }
        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();
        String sql = "SELECT id, username, full_name, email, address "
                + "FROM users WHERE id = ? AND deleted_at IS NULL LIMIT 1";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, partnerId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                String username = rs.getString("username");
                String fullName = rs.getString("full_name");
                String displayName = (fullName != null && !fullName.isBlank()) ? fullName : username;
                ChatDataModels.Conversation conv = new ChatDataModels.Conversation(
                        ChatDataModels.Conversation.directKey(partnerId),
                        displayName,
                        "@" + safeString(username),
                        "(Chưa có tin nhắn)",
                        "",
                        0,
                        false,
                        onlineSet.contains(partnerId),
                        false
                );
                conv.setDbId(partnerId);
                conv.setPartnerId(partnerId);
                conv.setPartnerUsername(username);
                conv.setEmail(rs.getString("email"));
                conv.setAddress(rs.getString("address"));
                return conv;
            }
        }
    }

    // =========================================================================
    // 2. Tải lịch sử tin nhắn (U11c — lọc per-user theo clears & deletions)
    // =========================================================================

    /**
     * Tải toàn bộ lịch sử tin nhắn 1-1 giữa {@code currentUserId} và {@code partnerId}
     * còn hiển thị đối với {@code currentUserId}.
     */
    public List<ChatDataModels.ChatMessage> getDirectMessages(long currentUserId, long partnerId)
            throws SQLException {
        if (currentUserId <= 0 || partnerId <= 0) {
            return Collections.emptyList();
        }

        String sql = "SELECT m.id, m.sender_id, m.recipient_id, m.content, m.is_encrypted, m.iv, m.key_version, m.sent_at, "
                + "       s.full_name AS sender_full_name, s.username AS sender_username "
                + "FROM messages m "
                + "JOIN users s ON s.id = m.sender_id "
                + "LEFT JOIN conversation_clears cc ON cc.user_id = ? AND cc.partner_id = ? "
                + "WHERE m.group_id IS NULL "
                + "  AND ((m.sender_id = ? AND m.recipient_id = ?) OR (m.sender_id = ? AND m.recipient_id = ?)) "
                + "  AND (cc.cleared_at IS NULL OR m.sent_at > cc.cleared_at) "
                + "  AND NOT EXISTS ( "
                + "      SELECT 1 FROM message_deletions md "
                + "      WHERE md.message_id = m.id AND md.user_id = ? "
                + "  ) "
                + "ORDER BY m.sent_at ASC, m.id ASC";

        List<ChatDataModels.ChatMessage> messages = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, currentUserId);
            ps.setLong(2, partnerId);
            ps.setLong(3, currentUserId);
            ps.setLong(4, partnerId);
            ps.setLong(5, partnerId);
            ps.setLong(6, currentUserId);
            ps.setLong(7, currentUserId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    messages.add(mapDirectMessageRow(rs, currentUserId, partnerId));
                }
            }
        }
        return messages;
    }

    /**
     * Tải toàn bộ lịch sử tin nhắn nhóm {@code groupId} còn hiển thị đối với {@code currentUserId}.
     */
    public List<ChatDataModels.ChatMessage> getGroupMessages(long currentUserId, long groupId)
            throws SQLException {
        if (currentUserId <= 0 || groupId <= 0) {
            return Collections.emptyList();
        }

        String sql = "SELECT m.id, m.sender_id, m.group_id, m.content, m.is_encrypted, m.iv, m.key_version, m.sent_at, "
                + "       s.full_name AS sender_full_name, s.username AS sender_username "
                + "FROM messages m "
                + "JOIN users s ON s.id = m.sender_id "
                + "LEFT JOIN conversation_clears cc ON cc.user_id = ? AND cc.group_id = m.group_id "
                + "WHERE m.group_id = ? "
                + "  AND EXISTS (SELECT 1 FROM group_members gm WHERE gm.group_id = m.group_id AND gm.user_id = ?) "
                + "  AND (cc.cleared_at IS NULL OR m.sent_at > cc.cleared_at) "
                + "  AND NOT EXISTS ( "
                + "      SELECT 1 FROM message_deletions md "
                + "      WHERE md.message_id = m.id AND md.user_id = ? "
                + "  ) "
                + "ORDER BY m.sent_at ASC, m.id ASC";

        List<ChatDataModels.ChatMessage> messages = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, currentUserId);
            ps.setLong(2, groupId);
            ps.setLong(3, currentUserId);
            ps.setLong(4, currentUserId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    messages.add(mapGroupMessageRow(rs, currentUserId));
                }
            }
        }
        return messages;
    }

    // =========================================================================
    // 3. Gửi tin nhắn & lưu PostgreSQL (U11a, U11b, U12f)
    // =========================================================================

    /**
     * Lưu tin nhắn 1-1 mới vào bảng {@code messages} và trả về đối tượng {@link ChatDataModels.ChatMessage}
     * có đủ {@code dbId} và {@code sentAt} thật từ PostgreSQL.
     */
    public ChatDataModels.ChatMessage sendPrivateMessage(
            long senderId, long recipientId, String senderDisplayName, String content) throws SQLException {
        if (senderId <= 0 || recipientId <= 0 || senderId == recipientId) {
            throw new IllegalArgumentException("Thông tin người gửi hoặc người nhận không hợp lệ.");
        }
        if (content == null || content.trim().isEmpty()) {
            throw new IllegalArgumentException("Nội dung tin nhắn không được để trống.");
        }
        String cleanContent = content.trim();

        try (Connection conn = DBConnection.getConnection()) {
            // Kiểm tra chặn 2 chiều
            if (isBlockedEitherWay(conn, senderId, recipientId)) {
                throw new IllegalStateException("Không thể gửi tin nhắn vì hai người đang ở trạng thái chặn.");
            }
            // Kiểm tra người nhận còn hoạt động
            if (!userExistsActive(conn, recipientId)) {
                throw new IllegalStateException("Người nhận không tồn tại hoặc tài khoản đã bị xóa.");
            }

            String insertSql = "INSERT INTO messages (sender_id, recipient_id, content, is_encrypted, sent_at) "
                    + "VALUES (?, ?, ?, FALSE, clock_timestamp()) RETURNING id, sent_at";
            long messageId;
            Timestamp sentAt;
            try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                ps.setLong(1, senderId);
                ps.setLong(2, recipientId);
                ps.setString(3, cleanContent);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("Không nhận được ID tin nhắn sau khi lưu vào cơ sở dữ liệu.");
                    }
                    messageId = rs.getLong("id");
                    sentAt = rs.getTimestamp("sent_at");
                }
            }

            String resolvedSender = (senderDisplayName != null && !senderDisplayName.isBlank())
                    ? senderDisplayName
                    : fetchUserDisplayName(conn, senderId);

            return new ChatDataModels.ChatMessage(
                    messageId,
                    senderId,
                    recipientId,
                    -1L,
                    resolvedSender,
                    cleanContent,
                    formatMessageTime(sentAt),
                    sentAt,
                    true,
                    false,
                    null,
                    null
            );
        }
    }

    /**
     * Lưu tin nhắn nhóm mới (hỗ trợ cả văn bản thường lẫn E2EE AES-GCM) vào bảng {@code messages}.
     */
    public ChatDataModels.ChatMessage sendGroupMessage(
            long senderId, long groupId, String senderDisplayName, String content,
            boolean isEncrypted, String iv, Integer keyVersion) throws SQLException {
        if (senderId <= 0 || groupId <= 0) {
            throw new IllegalArgumentException("Thông tin người gửi hoặc nhóm chat không hợp lệ.");
        }
        if (content == null || content.trim().isEmpty()) {
            throw new IllegalArgumentException("Nội dung tin nhắn không được để trống.");
        }
        String cleanContent = isEncrypted ? content : content.trim();

        try (Connection conn = DBConnection.getConnection()) {
            if (!isGroupMember(conn, groupId, senderId)) {
                throw new IllegalStateException("Bạn không còn là thành viên của nhóm này.");
            }

            String insertSql = "INSERT INTO messages (sender_id, group_id, content, is_encrypted, iv, key_version, sent_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, clock_timestamp()) RETURNING id, sent_at";
            long messageId;
            Timestamp sentAt;
            try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                ps.setLong(1, senderId);
                ps.setLong(2, groupId);
                ps.setString(3, cleanContent);
                ps.setBoolean(4, isEncrypted);
                if (iv != null) {
                    ps.setString(5, iv);
                } else {
                    ps.setNull(5, Types.VARCHAR);
                }
                if (keyVersion != null) {
                    ps.setInt(6, keyVersion);
                } else {
                    ps.setNull(6, Types.INTEGER);
                }
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("Không nhận được ID tin nhắn nhóm sau khi lưu.");
                    }
                    messageId = rs.getLong("id");
                    sentAt = rs.getTimestamp("sent_at");
                }
            }

            String resolvedSender = (senderDisplayName != null && !senderDisplayName.isBlank())
                    ? senderDisplayName
                    : fetchUserDisplayName(conn, senderId);

            return new ChatDataModels.ChatMessage(
                    messageId,
                    senderId,
                    -1L,
                    groupId,
                    resolvedSender,
                    cleanContent,
                    formatMessageTime(sentAt),
                    sentAt,
                    true,
                    isEncrypted,
                    iv,
                    keyVersion
            );
        }
    }

    /**
     * Lấy khóa nhóm AES-256 đã bọc bằng RSA Public Key của {@code userId} theo {@code keyVersion}
     * từ bảng {@code group_keys} (phục vụ giải mã tin nhắn nhóm E2EE khi cần).
     *
     * @param groupId    ID nhóm chat.
     * @param userId     ID thành viên hiện tại.
     * @param keyVersion phiên bản khóa của tin nhắn ({@code >= 1}).
     * @return chuỗi Base64 {@code encrypted_group_key}, hoặc {@code null} nếu không tìm thấy.
     */
    public String getEncryptedGroupKey(long groupId, long userId, int keyVersion) throws SQLException {
        if (groupId <= 0 || userId <= 0 || keyVersion < 1) {
            return null;
        }
        String sql = "SELECT encrypted_group_key FROM group_keys "
                + "WHERE group_id = ? AND user_id = ? AND key_version = ? LIMIT 1";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            ps.setLong(2, userId);
            ps.setInt(3, keyVersion);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString("encrypted_group_key") : null;
            }
        }
    }

    // =========================================================================
    // 4. Xóa tin nhắn per-user (U11d: conversation_clears, U11e: message_deletions)
    // =========================================================================

    /**
     * Xóa toàn bộ lịch sử hội thoại 1-1 đối với {@code userId} bằng bảng {@code conversation_clears} (U11d).
     * Không bao giờ xóa cứng bảng {@code messages}.
     */
    public void clearDirectConversation(long userId, long partnerId) throws SQLException {
        if (userId <= 0 || partnerId <= 0 || userId == partnerId) {
            throw new IllegalArgumentException("Thông tin cuộc trò chuyện 1-1 không hợp lệ.");
        }
        String sql = "INSERT INTO conversation_clears (user_id, partner_id, cleared_at) "
                + "VALUES (?, ?, clock_timestamp()) "
                + "ON CONFLICT (user_id, partner_id) WHERE partner_id IS NOT NULL "
                + "DO UPDATE SET cleared_at = clock_timestamp()";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            ps.setLong(2, partnerId);
            ps.executeUpdate();
        }
    }

    /**
     * Xóa toàn bộ lịch sử hội thoại nhóm đối với {@code userId} bằng bảng {@code conversation_clears} (U11d).
     * Không bao giờ xóa cứng bảng {@code messages}.
     */
    public void clearGroupConversation(long userId, long groupId) throws SQLException {
        if (userId <= 0 || groupId <= 0) {
            throw new IllegalArgumentException("Thông tin nhóm chat không hợp lệ.");
        }
        String sql = "INSERT INTO conversation_clears (user_id, group_id, cleared_at) "
                + "VALUES (?, ?, clock_timestamp()) "
                + "ON CONFLICT (user_id, group_id) WHERE group_id IS NOT NULL "
                + "DO UPDATE SET cleared_at = clock_timestamp()";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            ps.setLong(2, groupId);
            ps.executeUpdate();
        }
    }

    /**
     * Ẩn 1 tin nhắn đối với {@code userId} trong bảng {@code message_deletions} (U11e).
     * Không xóa cứng bảng {@code messages}.
     */
    public void deleteMessageForUser(long userId, long messageId) throws SQLException {
        if (userId <= 0 || messageId <= 0) {
            return;
        }
        deleteMessagesForUser(userId, Collections.singletonList(messageId));
    }

    /**
     * Ẩn 1 hoặc nhiều tin nhắn đối với {@code userId} trong bảng {@code message_deletions} (U11e).
     * Thực thi trong 1 giao dịch nguyên tử; không xóa cứng bảng {@code messages}.
     */
    public int deleteMessagesForUser(long userId, List<Long> messageIds) throws SQLException {
        if (userId <= 0 || messageIds == null || messageIds.isEmpty()) {
            return 0;
        }
        Set<Long> uniqueValidIds = new LinkedHashSet<>();
        for (Long id : messageIds) {
            if (id != null && id > 0) {
                uniqueValidIds.add(id);
            }
        }
        if (uniqueValidIds.isEmpty()) {
            return 0;
        }

        String sql = "INSERT INTO message_deletions (message_id, user_id, deleted_at) "
                + "VALUES (?, ?, clock_timestamp()) "
                + "ON CONFLICT (message_id, user_id) DO NOTHING";
        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (Long mid : uniqueValidIds) {
                    ps.setLong(1, mid);
                    ps.setLong(2, userId);
                    ps.addBatch();
                }
                int[] counts = ps.executeBatch();
                conn.commit();
                int inserted = 0;
                for (int c : counts) {
                    if (c > 0) inserted += c;
                }
                return inserted;
            } catch (SQLException ex) {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                }
                throw ex;
            }
        }
    }

    // =========================================================================
    // 5. Tìm kiếm tin nhắn (U11f: trong 1 hội thoại, U11g: toàn cục)
    // =========================================================================

    /**
     * Tìm kiếm chuỗi tin nhắn không phân biệt dấu trong lịch sử chat 1-1 với {@code partnerId} (U11f).
     * Trả về danh sách {@code messages.id} khớp theo thứ tự thời gian tăng dần.
     */
    public List<Long> searchDirectMessageIds(long currentUserId, long partnerId, String keyword)
            throws SQLException {
        if (currentUserId <= 0 || partnerId <= 0 || keyword == null || keyword.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String kw = keyword.trim();
        String sql = "SELECT m.id "
                + "FROM messages m "
                + "LEFT JOIN conversation_clears cc ON cc.user_id = ? AND cc.partner_id = ? "
                + "WHERE m.group_id IS NULL "
                + "  AND m.is_encrypted = FALSE "
                + "  AND ((m.sender_id = ? AND m.recipient_id = ?) OR (m.sender_id = ? AND m.recipient_id = ?)) "
                + "  AND (cc.cleared_at IS NULL OR m.sent_at > cc.cleared_at) "
                + "  AND NOT EXISTS ( "
                + "      SELECT 1 FROM message_deletions md "
                + "      WHERE md.message_id = m.id AND md.user_id = ? "
                + "  ) "
                + "  AND f_unaccent(lower(m.content)) LIKE '%' || f_unaccent(lower(?)) || '%' "
                + "ORDER BY m.sent_at ASC, m.id ASC";

        List<Long> ids = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, currentUserId);
            ps.setLong(2, partnerId);
            ps.setLong(3, currentUserId);
            ps.setLong(4, partnerId);
            ps.setLong(5, partnerId);
            ps.setLong(6, currentUserId);
            ps.setLong(7, currentUserId);
            ps.setString(8, kw);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong("id"));
                }
            }
        }
        return ids;
    }

    /**
     * Tìm kiếm chuỗi tin nhắn không phân biệt dấu trong lịch sử chat nhóm {@code groupId} (U11f).
     */
    public List<Long> searchGroupMessageIds(long currentUserId, long groupId, String keyword)
            throws SQLException {
        if (currentUserId <= 0 || groupId <= 0 || keyword == null || keyword.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String kw = keyword.trim();
        String sql = "SELECT m.id "
                + "FROM messages m "
                + "LEFT JOIN conversation_clears cc ON cc.user_id = ? AND cc.group_id = m.group_id "
                + "WHERE m.group_id = ? "
                + "  AND m.is_encrypted = FALSE "
                + "  AND EXISTS (SELECT 1 FROM group_members gm WHERE gm.group_id = m.group_id AND gm.user_id = ?) "
                + "  AND (cc.cleared_at IS NULL OR m.sent_at > cc.cleared_at) "
                + "  AND NOT EXISTS ( "
                + "      SELECT 1 FROM message_deletions md "
                + "      WHERE md.message_id = m.id AND md.user_id = ? "
                + "  ) "
                + "  AND f_unaccent(lower(m.content)) LIKE '%' || f_unaccent(lower(?)) || '%' "
                + "ORDER BY m.sent_at ASC, m.id ASC";

        List<Long> ids = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, currentUserId);
            ps.setLong(2, groupId);
            ps.setLong(3, currentUserId);
            ps.setLong(4, currentUserId);
            ps.setString(5, kw);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong("id"));
                }
            }
        }
        return ids;
    }

    /**
     * Tìm kiếm chuỗi tin nhắn toàn cục trên mọi cuộc trò chuyện (1-1 và/hoặc nhóm) của {@code currentUserId} (U11g).
     *
     * @param currentUserId ID người dùng hiện tại.
     * @param keyword       từ khóa tìm kiếm (hỗ trợ tiếng Việt có dấu và không dấu).
     * @param filterType    {@code 0} = Tất cả, {@code 1} = Chỉ cá nhân (1-1), {@code 2} = Chỉ nhóm chat.
     * @param onlineUserIds tập các {@code userId} đang online để gắn trạng thái hiển thị.
     * @return danh sách kết quả sắp xếp theo thời gian mới nhất trước.
     */
    public List<ChatDataModels.GlobalSearchResult> searchMessagesGlobal(
            long currentUserId, String keyword, int filterType, Set<Long> onlineUserIds) throws SQLException {
        if (currentUserId <= 0 || keyword == null || keyword.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String kw = keyword.trim();
        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();
        List<ChatDataModels.GlobalSearchResult> results = new ArrayList<>();

        try (Connection conn = DBConnection.getConnection()) {
            if (filterType == 0 || filterType == 1) {
                results.addAll(searchGlobalDirect(conn, currentUserId, kw, onlineSet));
            }
            if (filterType == 0 || filterType == 2) {
                results.addAll(searchGlobalGroup(conn, currentUserId, kw));
            }
        }

        results.sort(Comparator
                .comparing((ChatDataModels.GlobalSearchResult r) -> r.getMessage().getSentAt(),
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(r -> r.getMessage().getDbId(), Comparator.reverseOrder()));

        if (results.size() > MAX_GLOBAL_SEARCH_RESULTS) {
            return new ArrayList<>(results.subList(0, MAX_GLOBAL_SEARCH_RESULTS));
        }
        return results;
    }

    private List<ChatDataModels.GlobalSearchResult> searchGlobalDirect(
            Connection conn, long currentUserId, String keyword, Set<Long> onlineSet) throws SQLException {
        String sql = "SELECT m.id, m.sender_id, m.recipient_id, m.content, m.sent_at, "
                + "       s.full_name AS sender_full_name, s.username AS sender_username, "
                + "       p.id AS partner_id, p.username AS partner_username, p.full_name AS partner_full_name, "
                + "       p.email AS partner_email, p.address AS partner_address "
                + "FROM messages m "
                + "JOIN users s ON s.id = m.sender_id "
                + "JOIN users p ON p.id = CASE WHEN m.sender_id = ? THEN m.recipient_id ELSE m.sender_id END "
                + "LEFT JOIN conversation_clears cc ON cc.user_id = ? AND cc.partner_id = p.id "
                + "WHERE m.group_id IS NULL "
                + "  AND m.recipient_id IS NOT NULL "
                + "  AND m.is_encrypted = FALSE "
                + "  AND p.deleted_at IS NULL "
                + "  AND (m.sender_id = ? OR m.recipient_id = ?) "
                + "  AND (cc.cleared_at IS NULL OR m.sent_at > cc.cleared_at) "
                + "  AND NOT EXISTS ( "
                + "      SELECT 1 FROM message_deletions md "
                + "      WHERE md.message_id = m.id AND md.user_id = ? "
                + "  ) "
                + "  AND f_unaccent(lower(m.content)) LIKE '%' || f_unaccent(lower(?)) || '%' "
                + "ORDER BY m.sent_at DESC, m.id DESC "
                + "LIMIT " + MAX_GLOBAL_SEARCH_RESULTS;

        List<ChatDataModels.GlobalSearchResult> list = new ArrayList<>();
        Map<Long, ChatDataModels.Conversation> convCache = new HashMap<>();

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, currentUserId);
            ps.setLong(2, currentUserId);
            ps.setLong(3, currentUserId);
            ps.setLong(4, currentUserId);
            ps.setLong(5, currentUserId);
            ps.setString(6, keyword);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long partnerId = rs.getLong("partner_id");
                    String partnerUsername = rs.getString("partner_username");
                    String partnerFullName = rs.getString("partner_full_name");
                    String partnerEmail = rs.getString("partner_email");
                    String partnerAddress = rs.getString("partner_address");

                    ChatDataModels.Conversation conv = convCache.computeIfAbsent(partnerId, id -> {
                        String title = (partnerFullName != null && !partnerFullName.isBlank())
                                ? partnerFullName : partnerUsername;
                        ChatDataModels.Conversation c = new ChatDataModels.Conversation(
                                ChatDataModels.Conversation.directKey(partnerId),
                                title,
                                "@" + safeString(partnerUsername),
                                "",
                                "",
                                0,
                                false,
                                onlineSet.contains(partnerId),
                                false
                        );
                        c.setDbId(partnerId);
                        c.setPartnerId(partnerId);
                        c.setPartnerUsername(partnerUsername);
                        c.setEmail(partnerEmail);
                        c.setAddress(partnerAddress);
                        return c;
                    });

                    long msgId = rs.getLong("id");
                    long senderId = rs.getLong("sender_id");
                    String senderFullName = rs.getString("sender_full_name");
                    String senderUsername = rs.getString("sender_username");
                    String senderName = (senderFullName != null && !senderFullName.isBlank())
                            ? senderFullName : senderUsername;
                    String content = rs.getString("content");
                    Timestamp sentAt = rs.getTimestamp("sent_at");

                    ChatDataModels.ChatMessage msg = new ChatDataModels.ChatMessage(
                            msgId,
                            senderId,
                            partnerId,
                            -1L,
                            senderName,
                            content,
                            formatMessageTime(sentAt),
                            sentAt,
                            senderId == currentUserId,
                            false,
                            null,
                            null
                    );
                    list.add(new ChatDataModels.GlobalSearchResult(conv, msg, -1, content));
                }
            }
        }
        return list;
    }

    private List<ChatDataModels.GlobalSearchResult> searchGlobalGroup(
            Connection conn, long currentUserId, String keyword) throws SQLException {
        String sql = "SELECT m.id, m.sender_id, m.group_id, m.content, m.sent_at, "
                + "       s.full_name AS sender_full_name, s.username AS sender_username, "
                + "       g.name AS group_name, g.is_encrypted AS group_encrypted "
                + "FROM messages m "
                + "JOIN users s ON s.id = m.sender_id "
                + "JOIN chat_groups g ON g.id = m.group_id "
                + "JOIN group_members gm ON gm.group_id = g.id AND gm.user_id = ? "
                + "LEFT JOIN conversation_clears cc ON cc.user_id = ? AND cc.group_id = g.id "
                + "WHERE m.group_id IS NOT NULL "
                + "  AND m.is_encrypted = FALSE "
                + "  AND (cc.cleared_at IS NULL OR m.sent_at > cc.cleared_at) "
                + "  AND NOT EXISTS ( "
                + "      SELECT 1 FROM message_deletions md "
                + "      WHERE md.message_id = m.id AND md.user_id = ? "
                + "  ) "
                + "  AND f_unaccent(lower(m.content)) LIKE '%' || f_unaccent(lower(?)) || '%' "
                + "ORDER BY m.sent_at DESC, m.id DESC "
                + "LIMIT " + MAX_GLOBAL_SEARCH_RESULTS;

        List<ChatDataModels.GlobalSearchResult> list = new ArrayList<>();
        Map<Long, ChatDataModels.Conversation> convCache = new HashMap<>();

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, currentUserId);
            ps.setLong(2, currentUserId);
            ps.setLong(3, currentUserId);
            ps.setString(4, keyword);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long groupId = rs.getLong("group_id");
                    String groupName = rs.getString("group_name");
                    boolean groupEncrypted = rs.getBoolean("group_encrypted");

                    ChatDataModels.Conversation conv = convCache.computeIfAbsent(groupId, id -> {
                        ChatDataModels.Conversation c = new ChatDataModels.Conversation(
                                ChatDataModels.Conversation.groupKey(groupId),
                                groupName,
                                "Nhóm chat",
                                "",
                                "",
                                0,
                                true,
                                true,
                                groupEncrypted
                        );
                        c.setDbId(groupId);
                        c.setGroupId(groupId);
                        return c;
                    });

                    long msgId = rs.getLong("id");
                    long senderId = rs.getLong("sender_id");
                    String senderFullName = rs.getString("sender_full_name");
                    String senderUsername = rs.getString("sender_username");
                    String senderName = (senderFullName != null && !senderFullName.isBlank())
                            ? senderFullName : senderUsername;
                    String content = rs.getString("content");
                    Timestamp sentAt = rs.getTimestamp("sent_at");

                    ChatDataModels.ChatMessage msg = new ChatDataModels.ChatMessage(
                            msgId,
                            senderId,
                            -1L,
                            groupId,
                            senderName,
                            content,
                            formatMessageTime(sentAt),
                            sentAt,
                            senderId == currentUserId,
                            false,
                            null,
                            null
                    );
                    list.add(new ChatDataModels.GlobalSearchResult(conv, msg, -1, content));
                }
            }
        }
        return list;
    }

    // =========================================================================
    // Helper định dạng thời gian & ánh xạ dữ liệu
    // =========================================================================

    private static ChatDataModels.ChatMessage mapDirectMessageRow(
            ResultSet rs, long currentUserId, long partnerId) throws SQLException {
        long msgId = rs.getLong("id");
        long senderId = rs.getLong("sender_id");
        String senderFullName = rs.getString("sender_full_name");
        String senderUsername = rs.getString("sender_username");
        String senderName = (senderFullName != null && !senderFullName.isBlank()) ? senderFullName : senderUsername;
        String content = rs.getString("content");
        boolean isEncrypted = rs.getBoolean("is_encrypted");
        String iv = rs.getString("iv");
        int kv = rs.getInt("key_version");
        Integer keyVersion = rs.wasNull() ? null : kv;
        Timestamp sentAt = rs.getTimestamp("sent_at");

        return new ChatDataModels.ChatMessage(
                msgId,
                senderId,
                partnerId,
                -1L,
                senderName,
                content,
                formatMessageTime(sentAt),
                sentAt,
                senderId == currentUserId,
                isEncrypted,
                iv,
                keyVersion
        );
    }

    private static ChatDataModels.ChatMessage mapGroupMessageRow(
            ResultSet rs, long currentUserId) throws SQLException {
        long msgId = rs.getLong("id");
        long senderId = rs.getLong("sender_id");
        long groupId = rs.getLong("group_id");
        String senderFullName = rs.getString("sender_full_name");
        String senderUsername = rs.getString("sender_username");
        String senderName = (senderFullName != null && !senderFullName.isBlank()) ? senderFullName : senderUsername;
        String content = rs.getString("content");
        boolean isEncrypted = rs.getBoolean("is_encrypted");
        String iv = rs.getString("iv");
        int kv = rs.getInt("key_version");
        Integer keyVersion = rs.wasNull() ? null : kv;
        Timestamp sentAt = rs.getTimestamp("sent_at");

        return new ChatDataModels.ChatMessage(
                msgId,
                senderId,
                -1L,
                groupId,
                senderName,
                content,
                formatMessageTime(sentAt),
                sentAt,
                senderId == currentUserId,
                isEncrypted,
                iv,
                keyVersion
        );
    }

    /**
     * Định dạng nhãn thời gian hiển thị bên trong bong bóng tin nhắn.
     */
    public static String formatMessageTime(Timestamp ts) {
        if (ts == null) {
            return LocalDateTime.now().format(TIME_HM);
        }
        ZoneId zone = ZoneId.systemDefault();
        LocalDateTime ldt = ts.toInstant().atZone(zone).toLocalDateTime();
        LocalDate today = LocalDate.now(zone);
        LocalDate msgDate = ldt.toLocalDate();

        if (msgDate.equals(today)) {
            return ldt.format(TIME_HM);
        }
        if (msgDate.equals(today.minusDays(1))) {
            return "Hôm qua " + ldt.format(TIME_HM);
        }
        if (msgDate.getYear() == today.getYear()) {
            return ldt.format(DATE_DM_HM);
        }
        return ldt.format(DATE_DMY_HM);
    }

    /**
     * Định dạng nhãn thời gian ngắn gọn cho danh sách hội thoại bên Sidebar.
     */
    public static String formatConversationTime(Timestamp ts) {
        if (ts == null) {
            return "";
        }
        ZoneId zone = ZoneId.systemDefault();
        LocalDateTime ldt = ts.toInstant().atZone(zone).toLocalDateTime();
        LocalDate today = LocalDate.now(zone);
        LocalDate msgDate = ldt.toLocalDate();

        if (msgDate.equals(today)) {
            return ldt.format(TIME_HM);
        }
        if (msgDate.equals(today.minusDays(1))) {
            return "Hôm qua";
        }
        if (msgDate.getYear() == today.getYear()) {
            return ldt.format(DATE_DM);
        }
        return ldt.format(DATE_DMY);
    }

    /**
     * Định dạng nhãn phân cách ngày trong khung chat.
     */
    public static String formatDateDivider(Timestamp ts) {
        if (ts == null) {
            return "Hôm nay";
        }
        ZoneId zone = ZoneId.systemDefault();
        LocalDate msgDate = ts.toInstant().atZone(zone).toLocalDate();
        LocalDate today = LocalDate.now(zone);
        if (msgDate.equals(today)) {
            return "Hôm nay";
        }
        if (msgDate.equals(today.minusDays(1))) {
            return "Hôm qua";
        }
        return msgDate.format(DATE_DMY);
    }

    /**
     * Phân tích chuỗi timestamp từ gói tin Socket (ISO-8601 hoặc thời gian hiện tại nếu không phân tích được).
     */
    public static Timestamp parsePacketTimestamp(String raw) {
        if (raw != null && !raw.isBlank()) {
            try {
                return Timestamp.from(Instant.parse(raw.trim()));
            } catch (Exception ignored) {
            }
            try {
                return Timestamp.valueOf(raw.trim());
            } catch (Exception ignored) {
            }
        }
        return Timestamp.from(Instant.now());
    }

    private static boolean isBlockedEitherWay(Connection conn, long userA, long userB) throws SQLException {
        String sql = "SELECT 1 FROM blocked_users "
                + "WHERE (blocker_id = ? AND blocked_id = ?) OR (blocker_id = ? AND blocked_id = ?) LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userA);
            ps.setLong(2, userB);
            ps.setLong(3, userB);
            ps.setLong(4, userA);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static boolean userExistsActive(Connection conn, long userId) throws SQLException {
        String sql = "SELECT 1 FROM users WHERE id = ? AND deleted_at IS NULL LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static boolean isGroupMember(Connection conn, long groupId, long userId) throws SQLException {
        String sql = "SELECT 1 FROM group_members WHERE group_id = ? AND user_id = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static String fetchUserDisplayName(Connection conn, long userId) throws SQLException {
        String sql = "SELECT full_name, username FROM users WHERE id = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String full = rs.getString("full_name");
                    String uname = rs.getString("username");
                    return (full != null && !full.isBlank()) ? full : safeString(uname);
                }
            }
        }
        return "Người dùng";
    }

    private static String safeString(String s) {
        return s != null ? s : "";
    }
}
