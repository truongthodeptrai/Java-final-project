package user.dao;

import common.ConfigManager;
import common.CryptoUtil;
import common.DBConnection;
import common.EmailService;
import common.PasswordUtil;
import jakarta.mail.MessagingException;

import java.net.InetAddress;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;

/**
 * Lớp truy xuất cơ sở dữ liệu (DAO) cho luồng Tài khoản & Xác thực của phân hệ Người dùng (U1–U5).
 *
 * <p>Hỗ trợ:
 * <ul>
 *   <li>U1: Đăng ký tài khoản mới, kiểm tra trùng username/email, băm mật khẩu PBKDF2,
 *       sinh cặp khóa RSA-2048 và mã hóa Private Key theo mật khẩu.</li>
 *   <li>U2: Tải và cập nhật hồ sơ cá nhân trong bảng {@code users}.</li>
 *   <li>U3: Khởi tạo lại mật khẩu ngẫu nhiên, cập nhật hash vào DB và gửi email SMTP thực
 *       trong giao dịch an toàn (tự động rollback nếu gửi email thất bại).</li>
 *   <li>U4: Xác thực mật khẩu cũ, cập nhật hash mật khẩu mới và mã hóa lại {@code encrypted_private_key}.</li>
 *   <li>U5: Đăng nhập kiểm tra mật khẩu & trạng thái {@code locked}, ghi {@code login_history}
 *       (thành công/thất bại), ghi {@code app_open_logs} khi thành công và giải mã {@link PrivateKey}.</li>
 * </ul>
 */
public class UserAuthDAO {

    private static final int RESET_PASSWORD_LENGTH = 10;

    private static final String USER_SELECT_COLUMNS =
            "id, username, password_hash, full_name, address, date_of_birth, "
                    + "gender::text AS gender, email, status::text AS status, is_admin, "
                    + "public_key, encrypted_private_key, private_key_salt";

    /**
     * Bản ghi người dùng ánh xạ từ bảng {@code users}.
     */
    public static class UserRecord {
        private long id;
        private String username;
        private String passwordHash;
        private String fullName;
        private String address;
        private LocalDate dateOfBirth;
        private String gender; // 'male', 'female', 'other'
        private String email;
        private String status; // 'active', 'locked'
        private boolean admin;
        private String publicKey;
        private String encryptedPrivateKey;
        private String privateKeySalt;

        public long getId() { return id; }
        public void setId(long id) { this.id = id; }

        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }

        public String getPasswordHash() { return passwordHash; }
        public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

        public String getFullName() { return fullName; }
        public void setFullName(String fullName) { this.fullName = fullName; }

        public String getAddress() { return address; }
        public void setAddress(String address) { this.address = address; }

        public LocalDate getDateOfBirth() { return dateOfBirth; }
        public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }

        public String getGender() { return gender; }
        public void setGender(String gender) { this.gender = gender; }

        public String getDisplayGender() {
            return toDisplayGender(gender);
        }

        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }

        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }

        public boolean isLocked() {
            return "locked".equalsIgnoreCase(status);
        }

        public boolean isAdmin() { return admin; }
        public void setAdmin(boolean admin) { this.admin = admin; }

        public String getPublicKey() { return publicKey; }
        public void setPublicKey(String publicKey) { this.publicKey = publicKey; }

        public String getEncryptedPrivateKey() { return encryptedPrivateKey; }
        public void setEncryptedPrivateKey(String encryptedPrivateKey) { this.encryptedPrivateKey = encryptedPrivateKey; }

        public String getPrivateKeySalt() { return privateKeySalt; }
        public void setPrivateKeySalt(String privateKeySalt) { this.privateKeySalt = privateKeySalt; }

        public boolean hasE2eeKeys() {
            return publicKey != null && !publicKey.isBlank()
                    && encryptedPrivateKey != null && !encryptedPrivateKey.isBlank()
                    && privateKeySalt != null && !privateKeySalt.isBlank();
        }
    }

    /**
     * Kết quả xác thực đăng nhập (U5).
     */
    public static class LoginResult {
        public enum Status {
            SUCCESS,
            USER_NOT_FOUND,
            WRONG_PASSWORD,
            ACCOUNT_LOCKED
        }

        private final Status status;
        private final UserRecord user;
        private final PrivateKey privateKey;
        private final String message;

        public LoginResult(Status status, UserRecord user, PrivateKey privateKey, String message) {
            this.status = status;
            this.user = user;
            this.privateKey = privateKey;
            this.message = message;
        }

        public Status getStatus() { return status; }
        public boolean isSuccess() { return status == Status.SUCCESS; }
        public UserRecord getUser() { return user; }
        public PrivateKey getPrivateKey() { return privateKey; }
        public String getMessage() { return message; }
    }

    // =========================================================================
    // Tiện ích chuyển đổi giới tính UI <-> PostgreSQL ENUM gender_type
    // =========================================================================

    public static String toDbGender(String uiOrDbGender) {
        if (uiOrDbGender == null || uiOrDbGender.isBlank()) {
            return "other";
        }
        String normalized = uiOrDbGender.trim().toLowerCase();
        if ("nam".equals(normalized) || "male".equals(normalized)) {
            return "male";
        }
        if ("nữ".equals(normalized) || "nu".equals(normalized) || "female".equals(normalized)) {
            return "female";
        }
        return "other";
    }

    public static String toDisplayGender(String dbGender) {
        if (dbGender == null) {
            return "Khác";
        }
        String normalized = dbGender.trim().toLowerCase();
        if ("male".equals(normalized) || "nam".equals(normalized)) {
            return "Nam";
        }
        if ("female".equals(normalized) || "nữ".equals(normalized)) {
            return "Nữ";
        }
        return "Khác";
    }

    // =========================================================================
    // Kiểm tra tồn tại & Tra cứu người dùng
    // =========================================================================

    public boolean existsByUsername(String username) throws SQLException {
        String sql = "SELECT 1 FROM users WHERE lower(username) = lower(?) AND deleted_at IS NULL LIMIT 1";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public boolean existsByEmail(String email) throws SQLException {
        String sql = "SELECT 1 FROM users WHERE lower(email) = lower(?) AND deleted_at IS NULL LIMIT 1";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, email.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public boolean existsByEmailExceptUser(String email, long excludeUserId) throws SQLException {
        String sql = "SELECT 1 FROM users WHERE lower(email) = lower(?) AND id <> ? AND deleted_at IS NULL LIMIT 1";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, email.trim());
            ps.setLong(2, excludeUserId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public UserRecord findById(long userId) throws SQLException {
        String sql = "SELECT " + USER_SELECT_COLUMNS + " FROM users WHERE id = ? AND deleted_at IS NULL";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapRow(rs) : null;
            }
        }
    }

    public UserRecord findByUsernameOrEmail(String identifier) throws SQLException {
        if (identifier == null || identifier.isBlank()) {
            return null;
        }
        String trimmed = identifier.trim();
        String sql = "SELECT " + USER_SELECT_COLUMNS
                + " FROM users WHERE (lower(username) = lower(?) OR lower(email) = lower(?))"
                + " AND deleted_at IS NULL LIMIT 1";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, trimmed);
            ps.setString(2, trimmed);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapRow(rs) : null;
            }
        }
    }

    // =========================================================================
    // U1: Đăng ký tài khoản mới
    // =========================================================================

    /**
     * Đăng ký người dùng mới: kiểm tra trùng username/email, băm mật khẩu bằng {@link PasswordUtil},
     * sinh cặp khóa RSA-2048 & mã hóa Private Key bằng {@link CryptoUtil}, lưu vào bảng {@code users}.
     */
    public UserRecord register(
            String username,
            String rawPassword,
            String fullName,
            String email,
            String address,
            LocalDate dateOfBirth,
            String genderInput
    ) throws SQLException, GeneralSecurityException {
        String cleanUsername = username.trim();
        String cleanFullName = fullName.trim();
        String cleanEmail = email.trim();
        String cleanAddress = (address == null || address.isBlank()) ? null : address.trim();
        String dbGender = toDbGender(genderInput);

        if (existsByUsername(cleanUsername)) {
            throw new IllegalArgumentException("Tên đăng nhập '" + cleanUsername + "' đã tồn tại!");
        }
        if (existsByEmail(cleanEmail)) {
            throw new IllegalArgumentException("Địa chỉ Email '" + cleanEmail + "' đã được đăng ký!");
        }

        String passwordHash = PasswordUtil.hashPassword(rawPassword);

        // Sinh cặp khóa RSA-2048 và bảo vệ Private Key theo mật khẩu người dùng
        KeyPair keyPair = CryptoUtil.generateRsaKeyPair();
        String publicKeyBase64 = CryptoUtil.encodePublicKey(keyPair.getPublic());
        CryptoUtil.ProtectedPrivateKey protectedKey = CryptoUtil.encryptPrivateKey(keyPair.getPrivate(), rawPassword);

        String sql = "INSERT INTO users ("
                + "username, password_hash, full_name, address, date_of_birth, gender, email, "
                + "status, is_admin, public_key, encrypted_private_key, private_key_salt"
                + ") VALUES (?, ?, ?, ?, ?, CAST(? AS gender_type), ?, 'active'::account_status, FALSE, ?, ?, ?) "
                + "RETURNING id";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, cleanUsername);
            ps.setString(2, passwordHash);
            ps.setString(3, cleanFullName);
            if (cleanAddress != null) {
                ps.setString(4, cleanAddress);
            } else {
                ps.setNull(4, Types.VARCHAR);
            }
            if (dateOfBirth != null) {
                ps.setDate(5, Date.valueOf(dateOfBirth));
            } else {
                ps.setNull(5, Types.DATE);
            }
            ps.setString(6, dbGender);
            ps.setString(7, cleanEmail);
            ps.setString(8, publicKeyBase64);
            ps.setString(9, protectedKey.getEncryptedPrivateKey());
            ps.setString(10, protectedKey.getSalt());

            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Không nhận được ID tài khoản sau khi đăng ký.");
                }
                long newId = rs.getLong("id");
                UserRecord created = new UserRecord();
                created.setId(newId);
                created.setUsername(cleanUsername);
                created.setPasswordHash(passwordHash);
                created.setFullName(cleanFullName);
                created.setAddress(cleanAddress);
                created.setDateOfBirth(dateOfBirth);
                created.setGender(dbGender);
                created.setEmail(cleanEmail);
                created.setStatus("active");
                created.setAdmin(false);
                created.setPublicKey(publicKeyBase64);
                created.setEncryptedPrivateKey(protectedKey.getEncryptedPrivateKey());
                created.setPrivateKeySalt(protectedKey.getSalt());
                return created;
            }
        } catch (SQLException ex) {
            if ("23505".equals(ex.getSQLState())) {
                String msg = ex.getMessage() != null ? ex.getMessage().toLowerCase() : "";
                if (msg.contains("username")) {
                    throw new IllegalArgumentException("Tên đăng nhập '" + cleanUsername + "' đã tồn tại!");
                }
                if (msg.contains("email")) {
                    throw new IllegalArgumentException("Địa chỉ Email '" + cleanEmail + "' đã được đăng ký!");
                }
                throw new IllegalArgumentException("Tên đăng nhập hoặc Email đã tồn tại trong hệ thống!");
            }
            throw ex;
        }
    }

    // =========================================================================
    // U5: Đăng nhập + ghi login_history & app_open_logs + giải mã PrivateKey
    // =========================================================================

    /**
     * Xác thực người dùng bằng username hoặc email và mật khẩu:
     * <ul>
     *   <li>Nếu tài khoản đang {@code locked}: chặn đăng nhập ngay và ghi {@code login_history} thất bại ({@code account_locked}).</li>
     *   <li>Nếu sai mật khẩu: ghi {@code login_history} thất bại ({@code wrong_password}).</li>
     *   <li>Nếu thành công: giải mã {@link PrivateKey} (hoặc tự sinh cặp khóa RSA-2048 lần đầu cho tài khoản mẫu),
     *       <b>bắt buộc ghi cả {@code login_history} ({@code is_success = true}) và {@code app_open_logs}</b>.</li>
     * </ul>
     */
    public LoginResult authenticateAndRecordLogin(String identifier, String rawPassword)
            throws SQLException, GeneralSecurityException {
        UserRecord user = findByUsernameOrEmail(identifier);
        if (user == null) {
            return new LoginResult(
                    LoginResult.Status.USER_NOT_FOUND,
                    null,
                    null,
                    "Tên đăng nhập hoặc Email không tồn tại trong hệ thống!"
            );
        }

        String clientIp = resolveLocalIpAddress();
        String userAgent = resolveUserAgent();

        // Chặn ngay nếu tài khoản đang bị khóa (AGENTS.md mục 3.6)
        if (user.isLocked()) {
            try (Connection conn = DBConnection.getConnection()) {
                insertLoginHistory(conn, user.getId(), false, "account_locked", clientIp, userAgent);
            }
            return new LoginResult(
                    LoginResult.Status.ACCOUNT_LOCKED,
                    user,
                    null,
                    "Tài khoản @" + user.getUsername() + " hiện đang bị khóa. Vui lòng liên hệ quản trị viên!"
            );
        }

        // Kiểm tra mật khẩu hash PBKDF2
        if (!PasswordUtil.verifyPassword(rawPassword, user.getPasswordHash())) {
            try (Connection conn = DBConnection.getConnection()) {
                insertLoginHistory(conn, user.getId(), false, "wrong_password", clientIp, userAgent);
            }
            return new LoginResult(
                    LoginResult.Status.WRONG_PASSWORD,
                    user,
                    null,
                    "Mật khẩu không chính xác. Vui lòng kiểm tra lại!"
            );
        }

        // Mở khóa hoặc khởi tạo cặp khóa RSA-2048 cho E2EE
        PrivateKey unlockedPrivateKey;
        boolean needPersistKeys = false;
        if (user.hasE2eeKeys()) {
            try {
                unlockedPrivateKey = CryptoUtil.decryptPrivateKey(
                        user.getEncryptedPrivateKey(),
                        user.getPrivateKeySalt(),
                        rawPassword
                );
            } catch (GeneralSecurityException | IllegalArgumentException e) {
                // Xảy ra nếu mật khẩu vừa được đặt lại qua Quên mật khẩu (U3) hoặc Admin (A1d)
                // -> cấp lại cặp khóa RSA-2048 mới bảo vệ bằng mật khẩu hiện tại
                KeyPair newPair = CryptoUtil.generateRsaKeyPair();
                CryptoUtil.ProtectedPrivateKey protectedKey = CryptoUtil.encryptPrivateKey(newPair.getPrivate(), rawPassword);
                user.setPublicKey(CryptoUtil.encodePublicKey(newPair.getPublic()));
                user.setEncryptedPrivateKey(protectedKey.getEncryptedPrivateKey());
                user.setPrivateKeySalt(protectedKey.getSalt());
                unlockedPrivateKey = newPair.getPrivate();
                needPersistKeys = true;
            }
        } else {
            // Tài khoản mẫu (seed data) chưa có khóa RSA -> tự động sinh ở lần đăng nhập đầu tiên
            KeyPair newPair = CryptoUtil.generateRsaKeyPair();
            CryptoUtil.ProtectedPrivateKey protectedKey = CryptoUtil.encryptPrivateKey(newPair.getPrivate(), rawPassword);
            user.setPublicKey(CryptoUtil.encodePublicKey(newPair.getPublic()));
            user.setEncryptedPrivateKey(protectedKey.getEncryptedPrivateKey());
            user.setPrivateKeySalt(protectedKey.getSalt());
            unlockedPrivateKey = newPair.getPrivate();
            needPersistKeys = true;
        }

        // Giao dịch: cập nhật khóa (nếu mới sinh) + bắt buộc ghi login_history VÀ app_open_logs
        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (needPersistKeys) {
                    updateE2eeKeys(conn, user.getId(), user.getPublicKey(),
                            user.getEncryptedPrivateKey(), user.getPrivateKeySalt());
                }
                insertLoginHistory(conn, user.getId(), true, null, clientIp, userAgent);
                insertAppOpenLog(conn, user.getId());
                conn.commit();
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            }
        }

        return new LoginResult(LoginResult.Status.SUCCESS, user, unlockedPrivateKey, "Đăng nhập thành công!");
    }

    // =========================================================================
    // U2: Cập nhật thông tin hồ sơ cá nhân
    // =========================================================================

    public UserRecord updateProfile(
            long userId,
            String fullName,
            String email,
            String address,
            LocalDate dateOfBirth,
            String genderInput
    ) throws SQLException {
        String cleanFullName = fullName.trim();
        String cleanEmail = email.trim();
        String cleanAddress = (address == null || address.isBlank()) ? null : address.trim();
        String dbGender = toDbGender(genderInput);

        if (existsByEmailExceptUser(cleanEmail, userId)) {
            throw new IllegalArgumentException("Địa chỉ Email '" + cleanEmail + "' đã được sử dụng bởi tài khoản khác!");
        }

        String sql = "UPDATE users "
                + "SET full_name = ?, email = ?, address = ?, date_of_birth = ?, gender = CAST(? AS gender_type) "
                + "WHERE id = ? AND deleted_at IS NULL";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, cleanFullName);
            ps.setString(2, cleanEmail);
            if (cleanAddress != null) {
                ps.setString(3, cleanAddress);
            } else {
                ps.setNull(3, Types.VARCHAR);
            }
            if (dateOfBirth != null) {
                ps.setDate(4, Date.valueOf(dateOfBirth));
            } else {
                ps.setNull(4, Types.DATE);
            }
            ps.setString(5, dbGender);
            ps.setLong(6, userId);

            int affected = ps.executeUpdate();
            if (affected == 0) {
                throw new IllegalArgumentException("Không tìm thấy tài khoản cần cập nhật!");
            }
        } catch (SQLException ex) {
            if ("23505".equals(ex.getSQLState())) {
                throw new IllegalArgumentException("Địa chỉ Email '" + cleanEmail + "' đã được sử dụng bởi tài khoản khác!");
            }
            throw ex;
        }

        return findById(userId);
    }

    // =========================================================================
    // U3: Khởi tạo lại mật khẩu & Gửi email SMTP thực
    // =========================================================================

    /**
     * Tìm tài khoản theo username/email, sinh mật khẩu ngẫu nhiên, cập nhật hash vào DB
     * và gửi email chứa mật khẩu mới thông qua {@link EmailService}.
     * Nếu gửi email thất bại, giao dịch DB sẽ được rollback để bảo toàn mật khẩu cũ của người dùng.
     */
    public UserRecord resetPasswordAndSendEmail(String identifier) throws SQLException, MessagingException {
        if (!ConfigManager.isMailConfigured()) {
            throw new IllegalStateException(
                    "Chưa cấu hình thông tin gửi email SMTP (mail.host, mail.user, mail.password) trong file config.properties.");
        }

        UserRecord user = findByUsernameOrEmail(identifier);
        if (user == null) {
            throw new IllegalArgumentException("Không tìm thấy tài khoản nào khớp với tên đăng nhập hoặc email đã nhập!");
        }
        if (user.isLocked()) {
            throw new IllegalArgumentException(
                    "Tài khoản @" + user.getUsername() + " hiện đang bị khóa. Vui lòng liên hệ quản trị viên!");
        }
        if (user.getEmail() == null || user.getEmail().isBlank()) {
            throw new IllegalArgumentException("Tài khoản này chưa có địa chỉ email hợp lệ để nhận mật khẩu mới!");
        }

        String randomPassword = PasswordUtil.generateRandomPassword(RESET_PASSWORD_LENGTH);
        String newPasswordHash = PasswordUtil.hashPassword(randomPassword);

        String sql = "UPDATE users SET password_hash = ?, password_changed_at = now() "
                + "WHERE id = ? AND deleted_at IS NULL";

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, newPasswordHash);
                ps.setLong(2, user.getId());
                int affected = ps.executeUpdate();
                if (affected == 0) {
                    conn.rollback();
                    throw new IllegalArgumentException("Không thể cập nhật mật khẩu cho tài khoản này!");
                }

                // Gửi email thật qua SMTP trước khi commit DB
                EmailService.sendPasswordResetEmail(user.getEmail(), user.getUsername(), randomPassword);
                conn.commit();
            } catch (MessagingException | RuntimeException | SQLException ex) {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                }
                throw ex;
            }
        }

        return user;
    }

    // =========================================================================
    // U4: Đổi mật khẩu & Mã hóa lại Private Key E2EE theo mật khẩu mới
    // =========================================================================

    /**
     * Xác thực mật khẩu cũ, cập nhật hash mật khẩu mới vào {@code users}
     * và mã hóa lại {@code encrypted_private_key} (với salt + IV mới) bằng mật khẩu mới.
     *
     * @param userId           ID người dùng.
     * @param currentPassword  mật khẩu hiện tại cần xác thực.
     * @param newPassword      mật khẩu mới.
     * @param cachedPrivateKey {@link PrivateKey} đang mở khóa trong phiên (có thể {@code null}).
     * @return {@link PrivateKey} tương ứng để giữ đồng bộ trong {@link user.service.UserSession}.
     */
    public PrivateKey changePassword(
            long userId,
            String currentPassword,
            String newPassword,
            PrivateKey cachedPrivateKey
    ) throws SQLException, GeneralSecurityException {
        UserRecord user = findById(userId);
        if (user == null) {
            throw new IllegalArgumentException("Không tìm thấy thông tin tài khoản trong hệ thống!");
        }

        if (!PasswordUtil.verifyPassword(currentPassword, user.getPasswordHash())) {
            throw new IllegalArgumentException("Mật khẩu hiện tại không chính xác!");
        }

        PrivateKey privateKeyToProtect = cachedPrivateKey;
        String publicKeyToSave = user.getPublicKey();

        if (privateKeyToProtect == null) {
            if (user.hasE2eeKeys()) {
                try {
                    privateKeyToProtect = CryptoUtil.decryptPrivateKey(
                            user.getEncryptedPrivateKey(),
                            user.getPrivateKeySalt(),
                            currentPassword
                    );
                } catch (GeneralSecurityException | IllegalArgumentException ex) {
                    // Fallback nếu khóa cũ không còn khớp mật khẩu cũ
                    KeyPair freshPair = CryptoUtil.generateRsaKeyPair();
                    privateKeyToProtect = freshPair.getPrivate();
                    publicKeyToSave = CryptoUtil.encodePublicKey(freshPair.getPublic());
                }
            } else {
                KeyPair freshPair = CryptoUtil.generateRsaKeyPair();
                privateKeyToProtect = freshPair.getPrivate();
                publicKeyToSave = CryptoUtil.encodePublicKey(freshPair.getPublic());
            }
        }

        String newHash = PasswordUtil.hashPassword(newPassword);
        CryptoUtil.ProtectedPrivateKey reEncrypted = CryptoUtil.reEncryptPrivateKey(privateKeyToProtect, newPassword);

        String sql = "UPDATE users "
                + "SET password_hash = ?, password_changed_at = now(), "
                + "    public_key = ?, encrypted_private_key = ?, private_key_salt = ? "
                + "WHERE id = ? AND deleted_at IS NULL";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, newHash);
            ps.setString(2, publicKeyToSave);
            ps.setString(3, reEncrypted.getEncryptedPrivateKey());
            ps.setString(4, reEncrypted.getSalt());
            ps.setLong(5, userId);

            int affected = ps.executeUpdate();
            if (affected == 0) {
                throw new IllegalArgumentException("Không thể cập nhật mật khẩu cho tài khoản này!");
            }
        }

        return privateKeyToProtect;
    }

    // =========================================================================
    // Helper nội bộ
    // =========================================================================

    private void updateE2eeKeys(
            Connection conn,
            long userId,
            String publicKey,
            String encryptedPrivateKey,
            String privateKeySalt
    ) throws SQLException {
        String sql = "UPDATE users SET public_key = ?, encrypted_private_key = ?, private_key_salt = ? WHERE id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, publicKey);
            ps.setString(2, encryptedPrivateKey);
            ps.setString(3, privateKeySalt);
            ps.setLong(4, userId);
            ps.executeUpdate();
        }
    }

    private void insertLoginHistory(
            Connection conn,
            long userId,
            boolean isSuccess,
            String failureReason,
            String ipAddress,
            String userAgent
    ) throws SQLException {
        String sql = "INSERT INTO login_history (user_id, is_success, failure_reason, ip_address, user_agent) "
                + "VALUES (?, ?, ?, CAST(? AS inet), ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            ps.setBoolean(2, isSuccess);
            if (isSuccess) {
                ps.setNull(3, Types.VARCHAR);
            } else {
                ps.setString(3, failureReason != null ? failureReason : "login_failed");
            }
            if (ipAddress != null && !ipAddress.isBlank()) {
                ps.setString(4, ipAddress);
            } else {
                ps.setNull(4, Types.VARCHAR);
            }
            ps.setString(5, userAgent);
            ps.executeUpdate();
        }
    }

    private void insertAppOpenLog(Connection conn, long userId) throws SQLException {
        String sql = "INSERT INTO app_open_logs (user_id) VALUES (?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            ps.executeUpdate();
        }
    }

    private UserRecord mapRow(ResultSet rs) throws SQLException {
        UserRecord record = new UserRecord();
        record.setId(rs.getLong("id"));
        record.setUsername(rs.getString("username"));
        record.setPasswordHash(rs.getString("password_hash"));
        record.setFullName(rs.getString("full_name"));
        record.setAddress(rs.getString("address"));
        Date dob = rs.getDate("date_of_birth");
        if (dob != null) {
            record.setDateOfBirth(dob.toLocalDate());
        }
        record.setGender(rs.getString("gender"));
        record.setEmail(rs.getString("email"));
        record.setStatus(rs.getString("status"));
        record.setAdmin(rs.getBoolean("is_admin"));
        record.setPublicKey(rs.getString("public_key"));
        record.setEncryptedPrivateKey(rs.getString("encrypted_private_key"));
        record.setPrivateKeySalt(rs.getString("private_key_salt"));
        return record;
    }

    private static String resolveLocalIpAddress() {
        try {
            String hostAddress = InetAddress.getLocalHost().getHostAddress();
            return (hostAddress != null && !hostAddress.isBlank()) ? hostAddress : "127.0.0.1";
        } catch (Exception e) {
            return "127.0.0.1";
        }
    }

    private static String resolveUserAgent() {
        return "ChatConnect-UserApp/2.0 (Java " + System.getProperty("java.version", "17")
                + "; " + System.getProperty("os.name", "Desktop") + ")";
    }
}
