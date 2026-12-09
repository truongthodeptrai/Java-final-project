package common;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Properties;

/**
 * Quản lý kết nối JDBC tới cơ sở dữ liệu PostgreSQL dựa trên {@link ConfigManager}.
 *
 * <p>Cả phân hệ User (Pha 1) và phân hệ Admin (Pha 2) đều sử dụng lớp này làm điểm
 * mở kết nối duy nhất để đảm bảo không hardcode thông tin DB trong mã nguồn.
 *
 * <p>Khuyến nghị sử dụng với {@code try-with-resources}:
 * <pre>{@code
 * try (Connection conn = DBConnection.getConnection();
 *      PreparedStatement ps = conn.prepareStatement("SELECT id, username FROM users WHERE deleted_at IS NULL")) {
 *     try (ResultSet rs = ps.executeQuery()) {
 *         while (rs.next()) { ... }
 *     }
 * }
 * }</pre>
 */
public final class DBConnection {

    private static final String POSTGRES_DRIVER = "org.postgresql.Driver";
    private static final int DEFAULT_CONNECT_TIMEOUT_SECONDS = 10;
    private static final int DEFAULT_SOCKET_TIMEOUT_SECONDS = 30;

    static {
        try {
            Class.forName(POSTGRES_DRIVER);
        } catch (ClassNotFoundException ignored) {
            // Driver sẽ báo lỗi rõ ràng khi gọi getConnection() nếu thiếu postgresql JAR trong classpath
        }
    }

    private DBConnection() {
        // Utility class
    }

    /**
     * Mở một kết nối JDBC mới tới PostgreSQL theo thông số trong {@code config.properties}.
     *
     * @return đối tượng {@link Connection} đã kết nối sẵn sàng truy vấn.
     * @throws SQLException nếu kết nối thất bại (sai URL/tài khoản/mật khẩu, DB chưa chạy hoặc thiếu driver).
     */
    public static Connection getConnection() throws SQLException {
        String url = ConfigManager.getDbUrl();
        String user = ConfigManager.getDbUser();
        String password = ConfigManager.getDbPassword();

        Properties props = new Properties();
        props.setProperty("user", user);
        props.setProperty("password", password);
        props.setProperty("connectTimeout", String.valueOf(DEFAULT_CONNECT_TIMEOUT_SECONDS));
        props.setProperty("socketTimeout", String.valueOf(DEFAULT_SOCKET_TIMEOUT_SECONDS));
        props.setProperty("ApplicationName", "ChatConnect");

        return DriverManager.getConnection(url, props);
    }

    /**
     * Kiểm tra nhanh khả năng kết nối tới PostgreSQL.
     *
     * @return {@code true} nếu kết nối và thực thi truy vấn kiểm tra thành công; ngược lại {@code false}.
     */
    public static boolean testConnection() {
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT 1");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() && rs.getInt(1) == 1;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Kiểm tra kết nối PostgreSQL và trả về thông tin chi tiết (tên DB và phiên bản PostgreSQL).
     *
     * @return chuỗi mô tả kết quả kết nối thành công.
     * @throws SQLException nếu kết nối thất bại.
     */
    public static String testConnectionDetailed() throws SQLException {
        String sql = "SELECT current_database(), current_user, version()";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                String dbName = rs.getString(1);
                String dbUser = rs.getString(2);
                String version = rs.getString(3);
                String shortVersion = version != null && version.contains(",")
                        ? version.substring(0, version.indexOf(','))
                        : version;
                return "DB=" + dbName + ", User=" + dbUser + ", Engine=" + shortVersion;
            }
            throw new SQLException("Truy vấn kiểm tra kết nối không trả về dữ liệu.");
        }
    }

    /**
     * Đóng an toàn các tài nguyên JDBC ({@link ResultSet}, {@link PreparedStatement}, {@link Connection})
     * mà không ném ngoại lệ ra ngoài.
     *
     * @param resources danh sách tài nguyên cần đóng.
     */
    public static void closeQuietly(AutoCloseable... resources) {
        if (resources == null) {
            return;
        }
        for (AutoCloseable resource : resources) {
            if (resource != null) {
                try {
                    resource.close();
                } catch (Exception ignored) {
                    // Bỏ qua lỗi khi dọn dẹp tài nguyên
                }
            }
        }
    }
}
