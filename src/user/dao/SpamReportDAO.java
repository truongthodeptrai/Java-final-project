package user.dao;

import common.DBConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lớp truy xuất cơ sở dữ liệu (DAO) cho nghiệp vụ Báo cáo Spam / Vi phạm (U10).
 *
 * <p>Lưu báo cáo vào bảng {@code spam_reports} (kèm {@code category}, {@code reason}, {@code evidence},
 * {@code status = 'pending'}) để phân hệ Admin (Mục A4) xem và xử lý, đồng thời hỗ trợ chặn ngay
 * người dùng bị báo cáo trong cùng giao dịch nếu người báo cáo lựa chọn.
 */
public class SpamReportDAO {

    private static final int MAX_CATEGORY_LENGTH = 100;
    private static final int MAX_EVIDENCE_MESSAGES = 10;
    private static final DateTimeFormatter EVIDENCE_TIME_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    /**
     * Kết quả sau khi gửi báo cáo spam thành công.
     */
    public static class SubmitResult {
        private final long reportId;
        private final long reportedUserId;
        private final boolean blocked;

        public SubmitResult(long reportId, long reportedUserId, boolean blocked) {
            this.reportId = reportId;
            this.reportedUserId = reportedUserId;
            this.blocked = blocked;
        }

        public long getReportId() { return reportId; }
        public long getReportedUserId() { return reportedUserId; }
        public boolean isBlocked() { return blocked; }
    }

    /**
     * Lưu báo cáo spam vào bảng {@code spam_reports}, tùy chọn thực hiện block người bị báo cáo
     * (xóa {@code friendships}, xóa {@code friend_requests} 2 chiều và thêm vào {@code blocked_users})
     * trong cùng một giao dịch nguyên tử.
     *
     * @param reporterId     ID người gửi báo cáo.
     * @param reportedUserId ID người bị báo cáo.
     * @param category       phân loại vi phạm (tối đa 100 ký tự).
     * @param reason         mô tả lý do chi tiết (nếu rỗng sẽ dùng {@code category}).
     * @param evidence       bằng chứng tin nhắn trích dẫn (có thể {@code null}).
     * @param alsoBlock      {@code true} nếu đồng thời chặn người bị báo cáo.
     * @return {@link SubmitResult} chứa ID báo cáo vừa tạo.
     */
    public SubmitResult submitReport(
            long reporterId,
            long reportedUserId,
            String category,
            String reason,
            String evidence,
            boolean alsoBlock
    ) throws SQLException {
        if (reporterId <= 0 || reportedUserId <= 0) {
            throw new IllegalArgumentException("Không xác định được tài khoản người báo cáo hoặc đối tượng bị báo cáo.");
        }
        if (reporterId == reportedUserId) {
            throw new IllegalArgumentException("Bạn không thể tự báo cáo chính tài khoản của mình.");
        }

        String cleanCategory = (category != null && !category.isBlank()) ? category.trim() : "Vi phạm / Spam";
        if (cleanCategory.length() > MAX_CATEGORY_LENGTH) {
            cleanCategory = cleanCategory.substring(0, MAX_CATEGORY_LENGTH);
        }

        String cleanReason = (reason != null && !reason.isBlank()) ? reason.trim() : cleanCategory;
        String cleanEvidence = (evidence != null && !evidence.isBlank()) ? evidence.trim() : null;

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Kiểm tra người bị báo cáo tồn tại
                if (!userExistsActive(conn, reportedUserId)) {
                    conn.rollback();
                    throw new IllegalArgumentException("Tài khoản bị báo cáo không tồn tại hoặc đã bị xóa.");
                }

                String insertSql = "INSERT INTO spam_reports "
                        + "(reporter_id, reported_user_id, category, reason, evidence, status) "
                        + "VALUES (?, ?, ?, ?, ?, 'pending'::spam_status) RETURNING id";

                long reportId;
                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    ps.setLong(1, reporterId);
                    ps.setLong(2, reportedUserId);
                    ps.setString(3, cleanCategory);
                    ps.setString(4, cleanReason);
                    if (cleanEvidence != null) {
                        ps.setString(5, cleanEvidence);
                    } else {
                        ps.setNull(5, Types.VARCHAR);
                    }

                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            conn.rollback();
                            throw new SQLException("Không nhận được ID báo cáo spam sau khi lưu.");
                        }
                        reportId = rs.getLong("id");
                    }
                }

                // Tùy chọn chặn luôn người bị báo cáo trong cùng giao dịch
                if (alsoBlock) {
                    SocialDAO.blockUserInTransaction(conn, reporterId, reportedUserId);
                }

                conn.commit();
                return new SubmitResult(reportId, reportedUserId, alsoBlock);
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
     * Trích xuất tối đa 10 tin nhắn 1-1 gần nhất giữa 2 người dùng từ bảng {@code messages}
     * để đính kèm làm bằng chứng ({@code evidence}) nếu người dùng chọn đính kèm bằng chứng.
     */
    public String fetchRecentDirectMessageEvidence(long reporterId, long reportedUserId) throws SQLException {
        if (reporterId <= 0 || reportedUserId <= 0) {
            return null;
        }

        String sql = "SELECT u.username, m.content, m.sent_at "
                + "FROM messages m "
                + "JOIN users u ON u.id = m.sender_id "
                + "WHERE m.recipient_id IS NOT NULL "
                + "  AND ((m.sender_id = ? AND m.recipient_id = ?) OR (m.sender_id = ? AND m.recipient_id = ?)) "
                + "  AND NOT EXISTS ( "
                + "      SELECT 1 FROM message_deletions md "
                + "      WHERE md.message_id = m.id AND md.user_id = ? "
                + "  ) "
                + "ORDER BY m.sent_at DESC "
                + "LIMIT " + MAX_EVIDENCE_MESSAGES;

        List<String> lines = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, reporterId);
            ps.setLong(2, reportedUserId);
            ps.setLong(3, reportedUserId);
            ps.setLong(4, reporterId);
            ps.setLong(5, reporterId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String uname = rs.getString("username");
                    String content = rs.getString("content");
                    Timestamp sentAt = rs.getTimestamp("sent_at");
                    String timeStr = sentAt != null
                            ? sentAt.toInstant().atZone(ZoneId.systemDefault()).format(EVIDENCE_TIME_FMT)
                            : "";
                    lines.add("[" + timeStr + "] " + uname + ": " + content);
                }
            }
        }

        if (lines.isEmpty()) {
            return null;
        }
        Collections.reverse(lines);
        return String.join("\n", lines);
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
}
