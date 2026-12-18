package admin.dao;

import common.ConfigManager;
import common.DBConnection;
import common.EmailService;
import common.PasswordUtil;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * DAO thao tác dữ liệu tài khoản người dùng cho phân hệ Admin.
 *
 * <p>Yêu cầu database đã chạy script/chat_app.sql, bao gồm:
 * bảng users, enum account_status, enum gender_type, hàm f_unaccent()
 * và collation vi_icu.</p>
 *
 * <p>Mọi câu lệnh đều dùng PreparedStatement. Mật khẩu thô không bao giờ
 * được lưu xuống database; createUser/updatePassword dùng PasswordUtil.</p>
 */
public final class UserDAO {

    public enum SortBy {
        NAME,
        CREATED_AT
    }

    /**
     * DTO chỉ chứa các thông tin được phép hiển thị/quản lý trên màn hình Admin.
     * Không chứa password_hash.
     */
    public static final class User {
        private final long id;
        private final String username;
        private final String fullName;
        private final String address;
        private final LocalDate dateOfBirth;
        private final String gender;
        private final String email;
        private final String status;
        private final Instant createdAt;
        private final Instant lockedAt;

        private User(
                long id,
                String username,
                String fullName,
                String address,
                LocalDate dateOfBirth,
                String gender,
                String email,
                String status,
                Instant createdAt,
                Instant lockedAt
        ) {
            this.id = id;
            this.username = username;
            this.fullName = fullName;
            this.address = address;
            this.dateOfBirth = dateOfBirth;
            this.gender = gender;
            this.email = email;
            this.status = status;
            this.createdAt = createdAt;
            this.lockedAt = lockedAt;
        }

        public long getId() { return id; }
        public String getUsername() { return username; }
        public String getFullName() { return fullName; }
        public String getAddress() { return address; }
        public LocalDate getDateOfBirth() { return dateOfBirth; }
        public String getGender() { return gender; }
        public String getEmail() { return email; }
        public String getStatus() { return status; }
        public Instant getCreatedAt() { return createdAt; }
        public Instant getLockedAt() { return lockedAt; }

        public boolean isLocked() {
            return "locked".equalsIgnoreCase(status);
        }
    }


public static final class LoginHistory {
    private final Instant loggedInAt;
    private final boolean success;
    private final String failureReason;
    private final String ipAddress;
    private final String userAgent;

    public LoginHistory(Instant loggedInAt, boolean success,
                        String failureReason, String ipAddress,
                        String userAgent) {
        this.loggedInAt = loggedInAt;
        this.success = success;
        this.failureReason = failureReason;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
    }

    public Instant getLoggedInAt() { return loggedInAt; }
    public boolean isSuccess() { return success; }
    public String getFailureReason() { return failureReason; }
    public String getIpAddress() { return ipAddress; }
    public String getUserAgent() { return userAgent; }
}

public static final class Friend {
    private final long id;
    private final String username;
    private final String fullName;
    private final String email;
    private final Instant createdAt;

    public Friend(long id, String username, String fullName,
                  String email, Instant createdAt) {
        this.id = id;
        this.username = username;
        this.fullName = fullName;
        this.email = email;
        this.createdAt = createdAt;
    }

    public long getId() { return id; }
    public String getUsername() { return username; }
    public String getFullName() { return fullName; }
    public String getEmail() { return email; }
    public Instant getCreatedAt() { return createdAt; }
}


    private static final String USER_COLUMNS =
            "id, username, full_name, address, date_of_birth, " +
            "gender::text AS gender, email, status::text AS status, " +
            "created_at, locked_at";

    /**
     * Lấy danh sách tài khoản chưa bị xóa mềm.
     *
     * @param keyword từ khóa tìm theo username hoặc full_name, không phân biệt dấu.
     *                Truyền null/rỗng để không lọc từ khóa.
     * @param statusFilter "all", "active" hoặc "locked".
     * @param sortBy NAME (tên theo vi_icu) hoặc CREATED_AT (mới nhất trước).
     */
    public List<User> findUsers(String keyword, String statusFilter, SortBy sortBy)
            throws SQLException {

        String normalizedStatus = normalizeStatusFilter(statusFilter);
        String search = keyword == null ? "" : keyword.trim();

        StringBuilder sql = new StringBuilder(
                "SELECT " + USER_COLUMNS +
                " FROM users WHERE deleted_at IS NULL"
        );

        if (!search.isEmpty()) {
            sql.append(
                    " AND (" +
                    "f_unaccent(lower(username)) LIKE f_unaccent(lower(?)) " +
                    "OR f_unaccent(lower(full_name)) LIKE f_unaccent(lower(?))" +
                    ")"
            );
        }

        if (!"all".equals(normalizedStatus)) {
            sql.append(" AND status = CAST(? AS account_status)");
        }

        if (sortBy == SortBy.CREATED_AT) {
            sql.append(" ORDER BY created_at DESC, id DESC");
        } else {
            // first_name là generated column trong schema chat_app.sql.
            sql.append(
                    " ORDER BY first_name COLLATE \"vi_icu\" ASC NULLS LAST, " +
                    "full_name COLLATE \"vi_icu\" ASC, id ASC"
            );
        }

        List<User> users = new ArrayList<>();

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {

            int index = 1;
            if (!search.isEmpty()) {
                String pattern = "%" + search + "%";
                ps.setString(index++, pattern);
                ps.setString(index++, pattern);
            }
            if (!"all".equals(normalizedStatus)) {
                ps.setString(index, normalizedStatus);
            }

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    users.add(mapUser(rs));
                }
            }
        }

        return users;
    }

    /** Tìm một tài khoản theo ID, không trả về tài khoản đã xóa mềm. */
    public Optional<User> findById(long userId) throws SQLException {
        String sql = "SELECT " + USER_COLUMNS +
                " FROM users WHERE id = ? AND deleted_at IS NULL";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);

            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapUser(rs)) : Optional.empty();
            }
        }
    }

    /**
     * Kiểm tra username đã được dùng bởi tài khoản chưa xóa mềm hay chưa.
     * excludeUserId = null khi tạo mới; truyền ID hiện tại khi cập nhật.
     */
    public boolean usernameExists(String username, Long excludeUserId) throws SQLException {
        return valueExists("username", username, excludeUserId);
    }

    /** Kiểm tra email đã được dùng bởi tài khoản chưa xóa mềm hay chưa. */
    public boolean emailExists(String email, Long excludeUserId) throws SQLException {
        return valueExists("email", email, excludeUserId);
    }

    /**
     * Tạo tài khoản mới. password thô được hash bằng PasswordUtil trước khi INSERT.
     * gender nhận "male", "female", "other" hoặc null.
     *
     * @return ID của tài khoản vừa tạo.
     */
    public long createUser(
            String username,
            String rawPassword,
            String fullName,
            String address,
            LocalDate dateOfBirth,
            String gender,
            String email
    ) throws SQLException {

        validateUserFields(username, fullName, email);
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalArgumentException("Mật khẩu không được để trống.");
        }
        validateGender(gender);

        String sql =
                "INSERT INTO users " +
                "(username, password_hash, full_name, address, date_of_birth, gender, email) " +
                "VALUES (?, ?, ?, ?, ?, CAST(? AS gender_type), ?) " +
                "RETURNING id";

        String passwordHash = PasswordUtil.hashPassword(rawPassword);

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, username.trim());
            ps.setString(2, passwordHash);
            ps.setString(3, fullName.trim());
            setNullableString(ps, 4, address);
            setNullableDate(ps, 5, dateOfBirth);
            setNullableString(ps, 6, normalizeGender(gender));
            ps.setString(7, email.trim());

            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Không nhận được ID người dùng sau khi tạo.");
                }
                return rs.getLong(1);
            }
        }
    }

    /** Cập nhật thông tin cá nhân; không thay đổi username và mật khẩu. */
    public boolean updateUser(
            long userId,
            String fullName,
            String address,
            LocalDate dateOfBirth,
            String gender,
            String email
    ) throws SQLException {

        validateProfileFields(fullName, email);
        validateGender(gender);

        String sql =
                "UPDATE users SET full_name = ?, address = ?, date_of_birth = ?, " +
                "gender = CAST(? AS gender_type), email = ? " +
                "WHERE id = ? AND deleted_at IS NULL";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, fullName.trim());
            setNullableString(ps, 2, address);
            setNullableDate(ps, 3, dateOfBirth);
            setNullableString(ps, 4, normalizeGender(gender));
            ps.setString(5, email.trim());
            ps.setLong(6, userId);
            return ps.executeUpdate() == 1;
        }
    }

    /** Xóa mềm: đặt deleted_at, không DELETE vật lý. */
    public boolean softDeleteUser(long userId) throws SQLException {
        String sql =
                "UPDATE users SET deleted_at = now() " +
                "WHERE id = ? AND deleted_at IS NULL";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            return ps.executeUpdate() == 1;
        }
    }

    /**
     * Khóa hoặc mở khóa tài khoản.
     * Khi khóa: status='locked', locked_at=now().
     * Khi mở: status='active', locked_at=NULL.
     */
    public boolean setLocked(long userId, boolean locked) throws SQLException {
        String sql = locked
                ? "UPDATE users SET status = 'locked', locked_at = now() " +
                  "WHERE id = ? AND deleted_at IS NULL"
                : "UPDATE users SET status = 'active', locked_at = NULL " +
                  "WHERE id = ? AND deleted_at IS NULL";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            return ps.executeUpdate() == 1;
        }
    }

    /** Đổi mật khẩu tài khoản bằng hash PBKDF2 từ PasswordUtil. */
    public boolean updatePassword(long userId, String newRawPassword) throws SQLException {
        if (newRawPassword == null || newRawPassword.isBlank()) {
            throw new IllegalArgumentException("Mật khẩu mới không được để trống.");
        }

        String passwordHash = PasswordUtil.hashPassword(newRawPassword);
        String sql =
                "UPDATE users SET password_hash = ?, password_changed_at = now() " +
                "WHERE id = ? AND deleted_at IS NULL";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, passwordHash);
            ps.setLong(2, userId);
            return ps.executeUpdate() == 1;
        }
    }

    /**
     * Khởi tạo lại mật khẩu người dùng đã chọn và gửi vào email trong database.
     * Nếu email đã đổi từ lúc Admin xác nhận, yêu cầu xác nhận lại.
     * SMTP thất bại sẽ rollback cập nhật hash.
     */
    public String resetPasswordAndSendEmail(long userId, String confirmedEmail)
            throws SQLException, MessagingException {
        if (!ConfigManager.isMailConfigured()) {
            throw new IllegalStateException(
                    "Chưa cấu hình SMTP (mail.host, mail.user, mail.password) trong config.properties.");
        }
        try (Connection conn = DBConnection.getConnection()) {
            return resetPasswordAndSendEmail(conn, userId, confirmedEmail,
                    EmailService::sendPasswordResetEmail);
        }
    }

    // Cho phép kiểm thử giao dịch với JDBC và SMTP giả lập, không gửi email thật.
    @FunctionalInterface
    interface PasswordEmailSender {
        void send(String email, String username, String password) throws MessagingException;
    }

    static String resetPasswordAndSendEmail(Connection conn, long userId,
                                            String confirmedEmail, PasswordEmailSender sender)
            throws SQLException, MessagingException {
        if (userId <= 0 || confirmedEmail == null || confirmedEmail.isBlank()) {
            throw new IllegalArgumentException("Thông tin tài khoản hoặc email không hợp lệ.");
        }

        conn.setAutoCommit(false);
        boolean emailSent = false;
        try {
            String username;
            String email;
            // Khóa đúng bản ghi theo ID để email/mật khẩu không đổi giữa xác nhận và cập nhật.
            String selectSql = "SELECT username, email FROM users "
                    + "WHERE id = ? AND deleted_at IS NULL FOR UPDATE";
            try (PreparedStatement ps = conn.prepareStatement(selectSql)) {
                ps.setLong(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalArgumentException("Tài khoản không tồn tại hoặc đã bị xóa.");
                    }
                    username = rs.getString("username");
                    email = rs.getString("email");
                }
            }

            if (email == null || !email.trim().equals(confirmedEmail.trim())) {
                throw new IllegalArgumentException(
                        "Email đã thay đổi. Vui lòng làm mới danh sách và xác nhận lại.");
            }

            // Chỉ gửi tới một địa chỉ email, không chấp nhận chuỗi chứa nhiều người nhận.
            InternetAddress[] recipients = InternetAddress.parse(email.trim(), true);
            if (recipients.length != 1 || recipients[0].isGroup()) {
                throw new IllegalArgumentException("Tài khoản phải có một địa chỉ email hợp lệ.");
            }
            recipients[0].validate();
            String recipient = recipients[0].getAddress();

            String randomPassword = PasswordUtil.generateRandomPassword(16);
            String hash = PasswordUtil.hashPassword(randomPassword);
            String updateSql = "UPDATE users SET password_hash = ?, password_changed_at = now() "
                    + "WHERE id = ? AND deleted_at IS NULL";
            try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                ps.setString(1, hash);
                ps.setLong(2, userId);
                if (ps.executeUpdate() != 1) {
                    throw new SQLException("Không thể cập nhật mật khẩu cho tài khoản đã chọn.");
                }
            }

            // Gửi trước commit để giữ mật khẩu cũ nếu SMTP báo lỗi, như luồng User U3.
            sender.send(recipient, username, randomPassword);
            emailSent = true;
            conn.commit();
            return recipient;
        } catch (SQLException | MessagingException | RuntimeException ex) {
            try {
                conn.rollback();
            } catch (SQLException rollbackError) {
                ex.addSuppressed(rollbackError);
                throw new SQLException(
                        "Không xác nhận được trạng thái giao dịch. Hãy kiểm tra kết nối/database "
                                + "trước khi thử lại.", ex);
            }
            if (emailSent) {
                // SMTP đã nhận thư nhưng commit có thể thất bại; hai hệ thống không atomic.
                throw new SQLException(
                        "Email có thể đã được gửi nhưng chưa xác nhận được cập nhật mật khẩu. "
                                + "Kiểm tra database trước khi thử lại.", ex);
            }
            throw ex;
        }
    }

    private boolean valueExists(String column, String value, Long excludeUserId)
            throws SQLException {
        if (!"username".equals(column) && !"email".equals(column)) {
            throw new IllegalArgumentException("Cột kiểm tra không hợp lệ.");
        }
        if (value == null || value.isBlank()) {
            return false;
        }

        String sql = "SELECT 1 FROM users WHERE lower(" + column +
                ") = lower(?) AND deleted_at IS NULL";
        if (excludeUserId != null) {
            sql += " AND id <> ?";
        }
        sql += " LIMIT 1";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, value.trim());
            if (excludeUserId != null) {
                ps.setLong(2, excludeUserId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }


    /**
     * Lấy lịch sử đăng nhập của một người dùng.
     * Sắp xếp từ lần đăng nhập mới nhất.
     */
    public List<LoginHistory> findLoginHistory(long userId)
            throws SQLException {

        String sql =
                "SELECT logged_in_at, is_success, failure_reason, " +
                "host(ip_address) AS ip_address, user_agent " +
                "FROM login_history " +
                "WHERE user_id = ? " +
                "ORDER BY logged_in_at DESC, id DESC";

        List<LoginHistory> records = new ArrayList<>();

        try (Connection conn = DBConnection.getConnection();
            PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setLong(1, userId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp timestamp = rs.getTimestamp("logged_in_at");

                    records.add(new LoginHistory(
                            timestamp == null ? null : timestamp.toInstant(),
                            rs.getBoolean("is_success"),
                            rs.getString("failure_reason"),
                            rs.getString("ip_address"),
                            rs.getString("user_agent")
                    ));
                }
            }
        }

        return records;
    }

    /**
     * Lấy danh sách bạn bè của một người dùng.
     * Kiểm tra cả user_id_1 và user_id_2.
     */
    public List<Friend> findFriends(long userId)
            throws SQLException {

        String sql =
                "SELECT u.id, u.username, u.full_name, u.email, f.created_at " +
                "FROM friendships f " +
                "JOIN users u ON u.id = CASE " +
                "    WHEN f.user_id_1 = ? THEN f.user_id_2 " +
                "    ELSE f.user_id_1 END " +
                "WHERE (f.user_id_1 = ? OR f.user_id_2 = ?) " +
                "AND u.deleted_at IS NULL " +
                "ORDER BY u.full_name COLLATE \"vi_icu\" ASC";

        List<Friend> friends = new ArrayList<>();

        try (Connection conn = DBConnection.getConnection();
            PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setLong(1, userId);
            ps.setLong(2, userId);
            ps.setLong(3, userId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp timestamp = rs.getTimestamp("created_at");

                    friends.add(new Friend(
                            rs.getLong("id"),
                            rs.getString("username"),
                            rs.getString("full_name"),
                            rs.getString("email"),
                            timestamp == null ? null : timestamp.toInstant()
                    ));
                }
            }
        }

        return friends;
    }


    private static User mapUser(ResultSet rs) throws SQLException {
        Date dob = rs.getDate("date_of_birth");
        Timestamp created = rs.getTimestamp("created_at");
        Timestamp locked = rs.getTimestamp("locked_at");

        return new User(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("full_name"),
                rs.getString("address"),
                dob == null ? null : dob.toLocalDate(),
                rs.getString("gender"),
                rs.getString("email"),
                rs.getString("status"),
                created == null ? null : created.toInstant(),
                locked == null ? null : locked.toInstant()
        );
    }

    private static void validateUserFields(String username, String fullName, String email) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Tên đăng nhập không được để trống.");
        }
        validateProfileFields(fullName, email);
    }

    private static void validateProfileFields(String fullName, String email) {
        if (fullName == null || fullName.isBlank()) {
            throw new IllegalArgumentException("Họ tên không được để trống.");
        }
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email không được để trống.");
        }
        if (fullName.trim().length() > 100) {
            throw new IllegalArgumentException("Họ tên không được vượt quá 100 ký tự.");
        }
        if (email.trim().length() > 255) {
            throw new IllegalArgumentException("Email không được vượt quá 255 ký tự.");
        }
    }

    private static void validateGender(String gender) {
        String normalized = normalizeGender(gender);
        if (normalized != null &&
                !normalized.equals("male") &&
                !normalized.equals("female") &&
                !normalized.equals("other")) {
            throw new IllegalArgumentException("Giới tính phải là male, female, other hoặc để trống.");
        }
    }

    private static String normalizeGender(String gender) {
        if (gender == null || gender.isBlank()) {
            return null;
        }
        return gender.trim().toLowerCase();
    }

    private static String normalizeStatusFilter(String status) {
        if (status == null || status.isBlank() || "all".equalsIgnoreCase(status)
                || "Tất cả trạng thái".equalsIgnoreCase(status)) {
            return "all";
        }
        if ("active".equalsIgnoreCase(status)
                || "Đang hoạt động".equalsIgnoreCase(status)) {
            return "active";
        }
        if ("locked".equalsIgnoreCase(status)
                || "Đã khóa".equalsIgnoreCase(status)) {
            return "locked";
        }
        throw new IllegalArgumentException("Bộ lọc trạng thái không hợp lệ: " + status);
    }

    private static void setNullableString(
            PreparedStatement ps, int index, String value
    ) throws SQLException {
        if (value == null || value.isBlank()) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value.trim());
        }
    }

    private static void setNullableDate(
            PreparedStatement ps, int index, LocalDate value
    ) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.DATE);
        } else {
            ps.setDate(index, Date.valueOf(value));
        }
    }
}
