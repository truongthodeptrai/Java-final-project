package user.dao;

import common.DBConnection;
import user.ChatDataModels;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Lớp truy xuất cơ sở dữ liệu (DAO) cho nghiệp vụ Bạn bè, Lời mời kết bạn,
 * Chặn người dùng và Tìm kiếm người dùng hệ thống (U6–U9).
 *
 * <p>Tuân thủ quy chuẩn CSDL ChatConnect:
 * <ul>
 *   <li>100% truy vấn dùng {@link PreparedStatement}.</li>
 *   <li>Bảng {@code friendships} luôn lưu chuẩn {@code user_id_1 < user_id_2}.</li>
 *   <li>Tìm kiếm không dấu bằng {@code f_unaccent(lower(...))}, sắp xếp theo {@code COLLATE "vi_icu"}.</li>
 *   <li>Khi A chặn B: xóa {@code friendships}, xóa {@code friend_requests} 2 chiều và ghi {@code blocked_users}.</li>
 *   <li>Tìm kiếm người dùng (U9) tuyệt đối ẩn người đã chặn mình và người dùng đã soft-delete.</li>
 * </ul>
 */
public class SocialDAO {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final int MAX_SEARCH_RESULTS = 100;

    /**
     * Kết quả khi gửi lời mời kết bạn (U6b, U9).
     */
    public static class SendRequestResult {
        public enum Status {
            SENT,
            AUTO_ACCEPTED,
            ALREADY_FRIENDS,
            ALREADY_SENT,
            BLOCKED_BY_TARGET,
            BLOCKED_BY_ME,
            TARGET_NOT_FOUND
        }

        private final Status status;
        private final long requestId;
        private final String message;

        public SendRequestResult(Status status, long requestId, String message) {
            this.status = status;
            this.requestId = requestId;
            this.message = message;
        }

        public Status getStatus() { return status; }
        public long getRequestId() { return requestId; }
        public String getMessage() { return message; }
        public boolean isSuccess() { return status == Status.SENT || status == Status.AUTO_ACCEPTED; }
    }

    // =========================================================================
    // U6a & U8: Danh sách bạn bè (tải từ view v_friend_edges)
    // =========================================================================

    /**
     * Tải danh sách bạn bè của {@code currentUserId} từ view {@code v_friend_edges},
     * hỗ trợ lọc không dấu và gắn trạng thái online/offline thực theo {@code onlineUserIds}.
     */
    public List<ChatDataModels.Friend> getFriends(long currentUserId, String keyword, Set<Long> onlineUserIds)
            throws SQLException {
        if (currentUserId <= 0) {
            return Collections.emptyList();
        }
        String cleanKeyword = normalizeSearchKeyword(keyword);
        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();

        String sql = "SELECT u.id, u.username, u.full_name, u.email, u.address "
                + "FROM v_friend_edges fe "
                + "JOIN users u ON u.id = fe.friend_id "
                + "WHERE fe.user_id = ? "
                + "  AND u.deleted_at IS NULL "
                + "  AND (? = '' "
                + "       OR f_unaccent(lower(u.full_name)) LIKE '%' || f_unaccent(lower(?)) || '%' "
                + "       OR f_unaccent(lower(u.username))  LIKE '%' || f_unaccent(lower(?)) || '%') "
                + "ORDER BY u.first_name COLLATE \"vi_icu\", u.full_name COLLATE \"vi_icu\", u.username";

        List<ChatDataModels.Friend> results = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, currentUserId);
            ps.setString(2, cleanKeyword);
            ps.setString(3, cleanKeyword);
            ps.setString(4, cleanKeyword);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long friendId = rs.getLong("id");
                    boolean isOnline = onlineSet.contains(friendId);
                    String statusText = isOnline ? "Đang hoạt động" : "Ngoại tuyến";
                    results.add(new ChatDataModels.Friend(
                            friendId,
                            rs.getString("username"),
                            rs.getString("full_name"),
                            rs.getString("email"),
                            rs.getString("address"),
                            isOnline,
                            statusText
                    ));
                }
            }
        }
        return results;
    }

    // =========================================================================
    // U6c: Hủy kết bạn
    // =========================================================================

    /**
     * Hủy kết bạn giữa hai người dùng (tuân thủ chuẩn {@code user_id_1 < user_id_2}).
     *
     * @return {@code true} nếu đã xóa quan hệ bạn bè trong CSDL.
     */
    public boolean unfriend(long currentUserId, long friendId) throws SQLException {
        if (currentUserId <= 0 || friendId <= 0 || currentUserId == friendId) {
            return false;
        }
        long id1 = Math.min(currentUserId, friendId);
        long id2 = Math.max(currentUserId, friendId);

        String sql = "DELETE FROM friendships WHERE user_id_1 = ? AND user_id_2 = ?";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id1);
            ps.setLong(2, id2);
            return ps.executeUpdate() > 0;
        }
    }

    // =========================================================================
    // U6d: Block tài khoản & hủy kết bạn (Transaction)
    // =========================================================================

    /**
     * Chặn người dùng {@code blockedId} bởi {@code blockerId} trong 1 giao dịch nguyên tử:
     * <ol>
     *   <li>Xóa quan hệ trong {@code friendships} (nếu đang là bạn).</li>
     *   <li>Xóa toàn bộ {@code friend_requests} giữa 2 người theo cả 2 chiều.</li>
     *   <li>Lưu bản ghi vào {@code blocked_users}.</li>
     * </ol>
     */
    public boolean blockUser(long blockerId, long blockedId) throws SQLException {
        if (blockerId <= 0 || blockedId <= 0 || blockerId == blockedId) {
            throw new IllegalArgumentException("Không thể chặn tài khoản không hợp lệ hoặc chặn chính mình.");
        }

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                blockUserInTransaction(conn, blockerId, blockedId);
                conn.commit();
                return true;
            } catch (SQLException ex) {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                }
                throw ex;
            }
        }
    }

    /**
     * Thực hiện thao tác block (xóa friendships + xóa friend_requests 2 chiều + insert blocked_users)
     * trên một {@link Connection} đang mở giao dịch (tái sử dụng từ {@link SpamReportDAO}).
     */
    public static void blockUserInTransaction(Connection conn, long blockerId, long blockedId) throws SQLException {
        long id1 = Math.min(blockerId, blockedId);
        long id2 = Math.max(blockerId, blockedId);

        // 1. Xóa quan hệ bạn bè nếu có
        String deleteFriendshipSql = "DELETE FROM friendships WHERE user_id_1 = ? AND user_id_2 = ?";
        try (PreparedStatement ps = conn.prepareStatement(deleteFriendshipSql)) {
            ps.setLong(1, id1);
            ps.setLong(2, id2);
            ps.executeUpdate();
        }

        // 2. Xóa lời mời kết bạn cả 2 chiều
        String deleteRequestsSql = "DELETE FROM friend_requests "
                + "WHERE (sender_id = ? AND receiver_id = ?) OR (sender_id = ? AND receiver_id = ?)";
        try (PreparedStatement ps = conn.prepareStatement(deleteRequestsSql)) {
            ps.setLong(1, blockerId);
            ps.setLong(2, blockedId);
            ps.setLong(3, blockedId);
            ps.setLong(4, blockerId);
            ps.executeUpdate();
        }

        // 3. Lưu vào bảng blocked_users
        String insertBlockSql = "INSERT INTO blocked_users (blocker_id, blocked_id) "
                + "VALUES (?, ?) ON CONFLICT (blocker_id, blocked_id) DO NOTHING";
        try (PreparedStatement ps = conn.prepareStatement(insertBlockSql)) {
            ps.setLong(1, blockerId);
            ps.setLong(2, blockedId);
            ps.executeUpdate();
        }
    }

    /**
     * Kiểm tra {@code blockerId} có đang chặn {@code blockedId} hay không.
     */
    public boolean isBlocked(long blockerId, long blockedId) throws SQLException {
        if (blockerId <= 0 || blockedId <= 0) {
            return false;
        }
        String sql = "SELECT 1 FROM blocked_users WHERE blocker_id = ? AND blocked_id = ? LIMIT 1";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, blockerId);
            ps.setLong(2, blockedId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    // =========================================================================
    // U7a–b: Danh sách lời mời kết bạn chờ duyệt, Đồng ý & Từ chối
    // =========================================================================

    /**
     * Tải danh sách lời mời kết bạn đang chờ ({@code status = 'pending'}) gửi đến {@code receiverId}.
     */
    public List<ChatDataModels.FriendRequest> getPendingRequests(long receiverId, String keyword) throws SQLException {
        if (receiverId <= 0) {
            return Collections.emptyList();
        }
        String cleanKeyword = normalizeSearchKeyword(keyword);

        String sql = "SELECT fr.id AS request_id, fr.sender_id, fr.created_at, "
                + "       u.username, u.full_name, u.email, u.address "
                + "FROM friend_requests fr "
                + "JOIN users u ON u.id = fr.sender_id "
                + "WHERE fr.receiver_id = ? "
                + "  AND fr.status = 'pending' "
                + "  AND u.deleted_at IS NULL "
                + "  AND NOT EXISTS ( "
                + "      SELECT 1 FROM blocked_users b "
                + "      WHERE (b.blocker_id = ? AND b.blocked_id = u.id) "
                + "         OR (b.blocker_id = u.id AND b.blocked_id = ?) "
                + "  ) "
                + "  AND (? = '' "
                + "       OR f_unaccent(lower(u.full_name)) LIKE '%' || f_unaccent(lower(?)) || '%' "
                + "       OR f_unaccent(lower(u.username))  LIKE '%' || f_unaccent(lower(?)) || '%') "
                + "ORDER BY fr.created_at DESC";

        List<ChatDataModels.FriendRequest> list = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, receiverId);
            ps.setLong(2, receiverId);
            ps.setLong(3, receiverId);
            ps.setString(4, cleanKeyword);
            ps.setString(5, cleanKeyword);
            ps.setString(6, cleanKeyword);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long requestId = rs.getLong("request_id");
                    long senderId = rs.getLong("sender_id");
                    String username = rs.getString("username");
                    String fullName = rs.getString("full_name");
                    String email = rs.getString("email");
                    String address = rs.getString("address");
                    Timestamp createdAt = rs.getTimestamp("created_at");
                    String timeAgo = formatRelativeTime(createdAt);

                    list.add(new ChatDataModels.FriendRequest(
                            requestId,
                            senderId,
                            username,
                            fullName,
                            email,
                            address,
                            timeAgo,
                            "Muốn kết bạn với bạn"
                    ));
                }
            }
        }
        return list;
    }

    /**
     * Đồng ý lời mời kết bạn (U7b): cập nhật {@code friend_requests.status = 'accepted'}
     * và thêm quan hệ vào {@code friendships} đúng chuẩn {@code user_id_1 < user_id_2}.
     *
     * @return thông tin {@link ChatDataModels.Friend} vừa kết bạn.
     */
    public ChatDataModels.Friend acceptFriendRequest(long requestId, long currentUserId, Set<Long> onlineUserIds)
            throws SQLException {
        if (requestId <= 0 || currentUserId <= 0) {
            throw new IllegalArgumentException("Thông tin lời mời kết bạn không hợp lệ.");
        }

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String selectSql = "SELECT fr.id, fr.sender_id, u.username, u.full_name, u.email, u.address "
                        + "FROM friend_requests fr "
                        + "JOIN users u ON u.id = fr.sender_id "
                        + "WHERE fr.id = ? AND fr.receiver_id = ? AND fr.status = 'pending' AND u.deleted_at IS NULL "
                        + "FOR UPDATE";

                long senderId;
                String username;
                String fullName;
                String email;
                String address;

                try (PreparedStatement ps = conn.prepareStatement(selectSql)) {
                    ps.setLong(1, requestId);
                    ps.setLong(2, currentUserId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            conn.rollback();
                            throw new IllegalStateException("Lời mời kết bạn không còn tồn tại hoặc đã được xử lý.");
                        }
                        senderId = rs.getLong("sender_id");
                        username = rs.getString("username");
                        fullName = rs.getString("full_name");
                        email = rs.getString("email");
                        address = rs.getString("address");
                    }
                }

                // Kiểm tra block 2 chiều trước khi kết bạn
                if (isBlockedEitherWay(conn, currentUserId, senderId)) {
                    conn.rollback();
                    throw new IllegalStateException("Không thể chấp nhận lời mời vì tài khoản đang ở trạng thái chặn.");
                }

                // Đánh dấu đã chấp nhận (bao gồm cả lời mời ngược chiều nếu có)
                String updateSql = "UPDATE friend_requests SET status = 'accepted' "
                        + "WHERE status = 'pending' "
                        + "  AND ((id = ? AND receiver_id = ?) OR (sender_id = ? AND receiver_id = ?))";
                try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                    ps.setLong(1, requestId);
                    ps.setLong(2, currentUserId);
                    ps.setLong(3, currentUserId);
                    ps.setLong(4, senderId);
                    ps.executeUpdate();
                }

                // Thêm vào friendships đúng chuẩn user_id_1 < user_id_2
                insertFriendship(conn, currentUserId, senderId);

                conn.commit();

                boolean isOnline = onlineUserIds != null && onlineUserIds.contains(senderId);
                return new ChatDataModels.Friend(
                        senderId,
                        username,
                        fullName,
                        email,
                        address,
                        isOnline,
                        isOnline ? "Đang hoạt động" : "Ngoại tuyến"
                );
            } catch (SQLException | RuntimeException ex) {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                }
                throw ex;
            }
        }
    }

    /**
     * Từ chối lời mời kết bạn (U7b): cập nhật {@code friend_requests.status = 'rejected'}.
     */
    public boolean rejectFriendRequest(long requestId, long currentUserId) throws SQLException {
        if (requestId <= 0 || currentUserId <= 0) {
            return false;
        }
        String sql = "UPDATE friend_requests SET status = 'rejected' "
                + "WHERE id = ? AND receiver_id = ? AND status = 'pending'";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, requestId);
            ps.setLong(2, currentUserId);
            return ps.executeUpdate() > 0;
        }
    }

    // =========================================================================
    // U6b & U9: Gửi lời mời kết bạn (chặn tuyệt đối nếu bị block)
    // =========================================================================

    /**
     * Gửi lời mời kết bạn từ {@code senderId} đến {@code receiverId}.
     * <ul>
     *   <li>Chặn ngay nếu {@code receiverId} đã chặn {@code senderId} hoặc ngược lại.</li>
     *   <li>Nếu {@code receiverId} đã gửi sẵn lời mời chờ đến {@code senderId}, tự động chấp nhận và tạo {@code friendships}.</li>
     * </ul>
     */
    public SendRequestResult sendFriendRequest(long senderId, long receiverId) throws SQLException {
        if (senderId <= 0 || receiverId <= 0 || senderId == receiverId) {
            throw new IllegalArgumentException("Không thể gửi lời mời kết bạn đến tài khoản không hợp lệ.");
        }

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // 1. Kiểm tra người nhận tồn tại và chưa soft-delete
                if (!userExistsActive(conn, receiverId)) {
                    conn.rollback();
                    return new SendRequestResult(
                            SendRequestResult.Status.TARGET_NOT_FOUND, -1L,
                            "Người dùng không tồn tại hoặc đã bị xóa."
                    );
                }

                // 2. Kiểm tra bị người nhận chặn (AGENTS.md 3.6)
                if (isBlocked(conn, receiverId, senderId)) {
                    conn.rollback();
                    return new SendRequestResult(
                            SendRequestResult.Status.BLOCKED_BY_TARGET, -1L,
                            "Không thể gửi lời mời kết bạn vì bạn đã bị người dùng này chặn."
                    );
                }

                // 3. Kiểm tra mình đang chặn người nhận
                if (isBlocked(conn, senderId, receiverId)) {
                    conn.rollback();
                    return new SendRequestResult(
                            SendRequestResult.Status.BLOCKED_BY_ME, -1L,
                            "Bạn đang chặn người dùng này nên không thể gửi lời mời kết bạn."
                    );
                }

                // 4. Kiểm tra đã là bạn bè chưa
                if (areFriends(conn, senderId, receiverId)) {
                    conn.rollback();
                    return new SendRequestResult(
                            SendRequestResult.Status.ALREADY_FRIENDS, -1L,
                            "Hai bạn đã là bạn bè của nhau."
                    );
                }

                // 5. Kiểm tra đã gửi lời mời chờ trước đó chưa
                Long existingOutgoing = findPendingRequestId(conn, senderId, receiverId);
                if (existingOutgoing != null) {
                    conn.rollback();
                    return new SendRequestResult(
                            SendRequestResult.Status.ALREADY_SENT, existingOutgoing,
                            "Bạn đã gửi lời mời kết bạn cho người dùng này trước đó."
                    );
                }

                // 6. Nếu đối phương đã gửi lời mời chờ cho mình -> tự động đồng ý thành bạn bè
                Long existingIncoming = findPendingRequestId(conn, receiverId, senderId);
                if (existingIncoming != null) {
                    String acceptSql = "UPDATE friend_requests SET status = 'accepted' WHERE id = ?";
                    try (PreparedStatement ps = conn.prepareStatement(acceptSql)) {
                        ps.setLong(1, existingIncoming);
                        ps.executeUpdate();
                    }
                    insertFriendship(conn, senderId, receiverId);
                    conn.commit();
                    return new SendRequestResult(
                            SendRequestResult.Status.AUTO_ACCEPTED, existingIncoming,
                            "Người này đã gửi lời mời cho bạn trước đó. Hai bạn đã trở thành bạn bè!"
                    );
                }

                // 7. Tạo lời mời mới
                String insertSql = "INSERT INTO friend_requests (sender_id, receiver_id, status) "
                        + "VALUES (?, ?, 'pending') RETURNING id";
                long newId;
                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    ps.setLong(1, senderId);
                    ps.setLong(2, receiverId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            conn.rollback();
                            throw new SQLException("Không nhận được ID lời mời kết bạn sau khi lưu.");
                        }
                        newId = rs.getLong("id");
                    }
                }

                conn.commit();
                return new SendRequestResult(
                        SendRequestResult.Status.SENT, newId,
                        "Đã gửi lời mời kết bạn thành công!"
                );
            } catch (SQLException ex) {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                }
                if ("23505".equals(ex.getSQLState())) {
                    return new SendRequestResult(
                            SendRequestResult.Status.ALREADY_SENT, -1L,
                            "Bạn đã gửi lời mời kết bạn cho người dùng này trước đó."
                    );
                }
                throw ex;
            }
        }
    }

    // =========================================================================
    // U9: Tìm kiếm người dùng hệ thống (ẩn người đã block mình & soft-delete)
    // =========================================================================

    /**
     * Tìm kiếm người dùng theo {@code username} hoặc {@code full_name} (không dấu với {@code f_unaccent}).
     * Tuyệt đối ẩn người dùng đã chặn {@code currentUserId} và người dùng đã soft-delete ({@code deleted_at IS NOT NULL}).
     */
    public List<ChatDataModels.SearchUser> searchUsers(long currentUserId, String keyword, Set<Long> onlineUserIds)
            throws SQLException {
        if (currentUserId <= 0) {
            return Collections.emptyList();
        }
        String cleanKeyword = normalizeSearchKeyword(keyword);
        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();

        String sql = "SELECT u.id, u.username, u.full_name, u.email, u.address, "
                + "       EXISTS ( "
                + "           SELECT 1 FROM friendships f "
                + "           WHERE f.user_id_1 = LEAST(?, u.id) AND f.user_id_2 = GREATEST(?, u.id) "
                + "       ) AS is_friend, "
                + "       EXISTS ( "
                + "           SELECT 1 FROM friend_requests fr "
                + "           WHERE fr.sender_id = ? AND fr.receiver_id = u.id AND fr.status = 'pending' "
                + "       ) AS is_outgoing_pending, "
                + "       EXISTS ( "
                + "           SELECT 1 FROM friend_requests fr "
                + "           WHERE fr.sender_id = u.id AND fr.receiver_id = ? AND fr.status = 'pending' "
                + "       ) AS is_incoming_pending, "
                + "       EXISTS ( "
                + "           SELECT 1 FROM blocked_users b "
                + "           WHERE b.blocker_id = ? AND b.blocked_id = u.id "
                + "       ) AS is_blocked_by_me "
                + "FROM users u "
                + "WHERE u.deleted_at IS NULL "
                + "  AND u.id <> ? "
                + "  AND NOT EXISTS ( "
                + "      SELECT 1 FROM blocked_users b "
                + "      WHERE b.blocker_id = u.id AND b.blocked_id = ? "
                + "  ) "
                + "  AND (? = '' "
                + "       OR f_unaccent(lower(u.username))  LIKE '%' || f_unaccent(lower(?)) || '%' "
                + "       OR f_unaccent(lower(u.full_name)) LIKE '%' || f_unaccent(lower(?)) || '%') "
                + "ORDER BY u.first_name COLLATE \"vi_icu\", u.full_name COLLATE \"vi_icu\", u.username "
                + "LIMIT " + MAX_SEARCH_RESULTS;

        List<ChatDataModels.SearchUser> results = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, currentUserId);
            ps.setLong(2, currentUserId);
            ps.setLong(3, currentUserId);
            ps.setLong(4, currentUserId);
            ps.setLong(5, currentUserId);
            ps.setLong(6, currentUserId);
            ps.setLong(7, currentUserId);
            ps.setString(8, cleanKeyword);
            ps.setString(9, cleanKeyword);
            ps.setString(10, cleanKeyword);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long userId = rs.getLong("id");
                    String address = rs.getString("address");
                    String location = (address != null && !address.isBlank()) ? address : "Chưa cập nhật địa chỉ";
                    boolean isOnline = onlineSet.contains(userId);

                    results.add(new ChatDataModels.SearchUser(
                            userId,
                            rs.getString("username"),
                            rs.getString("full_name"),
                            rs.getString("email"),
                            location,
                            rs.getBoolean("is_friend"),
                            rs.getBoolean("is_outgoing_pending"),
                            rs.getBoolean("is_incoming_pending"),
                            rs.getBoolean("is_blocked_by_me"),
                            isOnline
                    ));
                }
            }
        }
        return results;
    }

    // =========================================================================
    // Tra cứu hỗ trợ (dùng cho ChatDetailsPanel, SpamReportDialog...)
    // =========================================================================

    /**
     * Tra cứu {@code users.id} theo {@code username} (không phân biệt hoa thường, bỏ qua ký tự '@' đầu nếu có).
     */
    public Long findUserIdByUsername(String username) throws SQLException {
        if (username == null || username.isBlank()) {
            return null;
        }
        String clean = username.trim();
        if (clean.startsWith("@")) {
            clean = clean.substring(1).trim();
        }
        if (clean.isEmpty()) {
            return null;
        }
        String sql = "SELECT id FROM users WHERE lower(username) = lower(?) AND deleted_at IS NULL LIMIT 1";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, clean);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong("id") : null;
            }
        }
    }

    /**
     * Tra cứu {@code users.id} theo {@code full_name} (chỉ dùng fallback khi không có username).
     */
    public Long findUserIdByFullName(String fullName) throws SQLException {
        if (fullName == null || fullName.isBlank()) {
            return null;
        }
        String sql = "SELECT id FROM users WHERE lower(full_name) = lower(?) AND deleted_at IS NULL LIMIT 1";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, fullName.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong("id") : null;
            }
        }
    }

    // =========================================================================
    // Helper nội bộ
    // =========================================================================

    private static void insertFriendship(Connection conn, long userA, long userB) throws SQLException {
        long id1 = Math.min(userA, userB);
        long id2 = Math.max(userA, userB);
        String sql = "INSERT INTO friendships (user_id_1, user_id_2) VALUES (?, ?) "
                + "ON CONFLICT (user_id_1, user_id_2) DO NOTHING";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id1);
            ps.setLong(2, id2);
            ps.executeUpdate();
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

    private static boolean areFriends(Connection conn, long userA, long userB) throws SQLException {
        long id1 = Math.min(userA, userB);
        long id2 = Math.max(userA, userB);
        String sql = "SELECT 1 FROM friendships WHERE user_id_1 = ? AND user_id_2 = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id1);
            ps.setLong(2, id2);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static boolean isBlocked(Connection conn, long blockerId, long blockedId) throws SQLException {
        String sql = "SELECT 1 FROM blocked_users WHERE blocker_id = ? AND blocked_id = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, blockerId);
            ps.setLong(2, blockedId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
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

    private static Long findPendingRequestId(Connection conn, long senderId, long receiverId) throws SQLException {
        String sql = "SELECT id FROM friend_requests "
                + "WHERE sender_id = ? AND receiver_id = ? AND status = 'pending' LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, senderId);
            ps.setLong(2, receiverId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong("id") : null;
            }
        }
    }

    private static String normalizeSearchKeyword(String keyword) {
        if (keyword == null) {
            return "";
        }
        String trimmed = keyword.trim();
        if (trimmed.startsWith("@")) {
            trimmed = trimmed.substring(1).trim();
        }
        return trimmed;
    }

    private static String formatRelativeTime(Timestamp timestamp) {
        if (timestamp == null) {
            return "Vừa xong";
        }
        Instant now = Instant.now();
        Instant then = timestamp.toInstant();
        Duration diff = Duration.between(then, now);
        if (diff.isNegative() || diff.toMinutes() < 1) {
            return "Vừa xong";
        }
        long minutes = diff.toMinutes();
        if (minutes < 60) {
            return minutes + " phút trước";
        }
        long hours = diff.toHours();
        if (hours < 24) {
            return hours + " giờ trước";
        }
        long days = diff.toDays();
        if (days == 1) {
            return "Hôm qua";
        }
        if (days < 7) {
            return days + " ngày trước";
        }
        return then.atZone(ZoneId.systemDefault()).toLocalDate().format(DATE_FORMATTER);
    }
}
