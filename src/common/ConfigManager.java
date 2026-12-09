package common;

import java.io.BufferedReader;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Quản lý cấu hình tập trung cho toàn bộ hệ thống ChatConnect (User, Admin, Server).
 *
 * <p>Thứ tự ưu tiên tìm kiếm tập tin {@code config.properties}:
 * <ol>
 *   <li>Đường dẫn chỉ định qua JVM system property {@code -Dchatconnect.config=...} (nếu có).</li>
 *   <li>Thư mục chứa file {@code .jar} đang thực thi (đáp ứng yêu cầu đóng gói {@code release/}).</li>
 *   <li>Thư mục làm việc hiện tại ({@code user.dir}) — thường là thư mục gốc project khi chạy từ IDE/CLI.</li>
 *   <li>Thư mục cha của thư mục class biên dịch (ví dụ {@code bin/..} hoặc {@code out/..}).</li>
 *   <li>Thư mục con {@code Java-final-project/} nằm trong {@code user.dir} (nếu chạy từ thư mục cha).</li>
 * </ol>
 *
 * <p>Cách dùng nhanh cho cả phân hệ User và Admin:
 * <pre>{@code
 * String url = ConfigManager.getDbUrl();
 * String user = ConfigManager.getDbUser();
 * int port = ConfigManager.getServerPort();
 * }</pre>
 */
public final class ConfigManager {

    /** Tên tập tin cấu hình mặc định. */
    public static final String CONFIG_FILE_NAME = "config.properties";

    /** Tên JVM system property cho phép ghi đè đường dẫn file cấu hình. */
    public static final String CONFIG_PATH_PROPERTY = "chatconnect.config";

    private static final Object LOCK = new Object();
    private static volatile Properties properties;
    private static volatile Path loadedConfigPath;

    private ConfigManager() {
        // Utility class
    }

    /**
     * Đảm bảo file cấu hình đã được nạp vào bộ nhớ (lazy-load, an toàn đa luồng).
     */
    private static void ensureLoaded() {
        if (properties == null) {
            synchronized (LOCK) {
                if (properties == null) {
                    reload();
                }
            }
        }
    }

    /**
     * Nạp lại toàn bộ cấu hình từ tập tin {@code config.properties}.
     *
     * @throws IllegalStateException nếu không tìm thấy file cấu hình hoặc không đọc được file.
     */
    public static void reload() {
        synchronized (LOCK) {
            Path configPath = resolveConfigPath();
            if (configPath == null) {
                throw new IllegalStateException(
                        "Không tìm thấy tập tin '" + CONFIG_FILE_NAME + "'. "
                                + "Hãy đặt file config.properties cùng thư mục với file .jar hoặc ở thư mục gốc project.");
            }

            Properties loaded = new Properties();
            try (BufferedReader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
                loaded.load(reader);
            } catch (IOException e) {
                throw new IllegalStateException(
                        "Không thể đọc tập tin cấu hình tại: " + configPath.toAbsolutePath(), e);
            }

            properties = loaded;
            loadedConfigPath = configPath.toAbsolutePath().normalize();
        }
    }

    /**
     * Xác định đường dẫn tập tin {@code config.properties} theo đúng thứ tự ưu tiên.
     *
     * @return {@link Path} đến tập tin tồn tại, hoặc {@code null} nếu không tìm thấy.
     */
    private static Path resolveConfigPath() {
        List<Path> candidates = new ArrayList<>();

        // 1. Ghi đè qua -Dchatconnect.config=...
        String explicitPath = System.getProperty(CONFIG_PATH_PROPERTY);
        if (explicitPath != null && !explicitPath.isBlank()) {
            candidates.add(Paths.get(explicitPath.trim()));
        }

        // 2. Cùng thư mục với file .jar (hoặc thư mục chứa class / cha của bin|out)
        try {
            CodeSource codeSource = ConfigManager.class.getProtectionDomain().getCodeSource();
            if (codeSource != null && codeSource.getLocation() != null) {
                Path codeLocation = Paths.get(codeSource.getLocation().toURI()).toAbsolutePath().normalize();
                if (Files.isRegularFile(codeLocation)) {
                    // Đang chạy từ file .jar -> ưu tiên tuyệt đối file config.properties cùng thư mục .jar
                    Path jarDir = codeLocation.getParent();
                    if (jarDir != null) {
                        candidates.add(jarDir.resolve(CONFIG_FILE_NAME));
                    }
                } else if (Files.isDirectory(codeLocation)) {
                    // Đang chạy từ thư mục classes (ví dụ bin/ hoặc out/)
                    candidates.add(codeLocation.resolve(CONFIG_FILE_NAME));
                    Path parentDir = codeLocation.getParent();
                    if (parentDir != null) {
                        candidates.add(parentDir.resolve(CONFIG_FILE_NAME));
                    }
                }
            }
        } catch (URISyntaxException | SecurityException ignored) {
            // Bỏ qua và dùng fallback user.dir bên dưới
        }

        // 3. Thư mục làm việc hiện tại (thư mục gốc project khi chạy từ IDE hoặc terminal)
        Path workingDir = Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        candidates.add(workingDir.resolve(CONFIG_FILE_NAME));

        // 4. Fallback khi mở workspace ở thư mục cha chứa Java-final-project/
        candidates.add(workingDir.resolve("Java-final-project").resolve(CONFIG_FILE_NAME));

        for (Path candidate : candidates) {
            if (candidate != null && Files.isRegularFile(candidate)) {
                return candidate.toAbsolutePath().normalize();
            }
        }
        return null;
    }

    /**
     * Trả về đường dẫn tuyệt đối của tập tin {@code config.properties} đang được sử dụng.
     *
     * @return đường dẫn file cấu hình đã nạp.
     */
    public static Path getLoadedConfigPath() {
        ensureLoaded();
        return loadedConfigPath;
    }

    /**
     * Lấy giá trị cấu hình theo khóa (đã cắt khoảng trắng đầu/cuối).
     *
     * @param key tên khóa trong {@code config.properties}.
     * @return giá trị cấu hình, hoặc {@code null} nếu không tồn tại.
     */
    public static String get(String key) {
        ensureLoaded();
        String value = properties.getProperty(key);
        return value != null ? value.trim() : null;
    }

    /**
     * Lấy giá trị cấu hình theo khóa, trả về giá trị mặc định nếu thiếu hoặc rỗng.
     *
     * @param key          tên khóa cấu hình.
     * @param defaultValue giá trị mặc định.
     * @return giá trị cấu hình hoặc {@code defaultValue}.
     */
    public static String get(String key, String defaultValue) {
        String value = get(key);
        return (value == null || value.isEmpty()) ? defaultValue : value;
    }

    /**
     * Lấy giá trị cấu hình bắt buộc phải có và khác rỗng.
     *
     * @param key tên khóa cấu hình.
     * @return giá trị cấu hình hợp lệ.
     * @throws IllegalStateException nếu khóa không tồn tại hoặc rỗng.
     */
    public static String getRequired(String key) {
        String value = get(key);
        if (value == null || value.isEmpty()) {
            throw new IllegalStateException(
                    "Thiếu cấu hình bắt buộc '" + key + "' trong file: " + getLoadedConfigPath());
        }
        return value;
    }

    /**
     * Lấy giá trị số nguyên từ cấu hình.
     *
     * @param key          tên khóa cấu hình.
     * @param defaultValue giá trị mặc định nếu thiếu hoặc không phải số nguyên hợp lệ.
     * @return giá trị kiểu {@code int}.
     */
    public static int getInt(String key, int defaultValue) {
        String value = get(key);
        if (value == null || value.isEmpty()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /**
     * Lấy giá trị boolean từ cấu hình.
     *
     * @param key          tên khóa cấu hình.
     * @param defaultValue giá trị mặc định nếu khóa không tồn tại.
     * @return giá trị kiểu {@code boolean}.
     */
    public static boolean getBoolean(String key, boolean defaultValue) {
        String value = get(key);
        if (value == null || value.isEmpty()) {
            return defaultValue;
        }
        return Boolean.parseBoolean(value);
    }

    // -------------------------------------------------------------------------
    // Nhóm cấu hình PostgreSQL (DB)
    // -------------------------------------------------------------------------

    /** @return JDBC URL kết nối PostgreSQL ({@code db.url}). */
    public static String getDbUrl() {
        return getRequired("db.url");
    }

    /** @return Tên người dùng PostgreSQL ({@code db.user}). */
    public static String getDbUser() {
        return getRequired("db.user");
    }

    /** @return Mật khẩu PostgreSQL ({@code db.password}), cho phép chuỗi rỗng nếu DB local không đặt mật khẩu. */
    public static String getDbPassword() {
        String value = get("db.password");
        return value != null ? value : "";
    }

    // -------------------------------------------------------------------------
    // Nhóm cấu hình TCP Socket Server
    // -------------------------------------------------------------------------

    /** @return Địa chỉ host của ChatServer ({@code server.host}), mặc định {@code localhost}. */
    public static String getServerHost() {
        return get("server.host", "localhost");
    }

    /** @return Cổng TCP của ChatServer ({@code server.port}), mặc định {@code 5555}. */
    public static int getServerPort() {
        return getInt("server.port", 5555);
    }

    // -------------------------------------------------------------------------
    // Nhóm cấu hình SMTP Email
    // -------------------------------------------------------------------------

    /** @return Máy chủ SMTP ({@code mail.host}), mặc định {@code smtp.gmail.com}. */
    public static String getMailHost() {
        return get("mail.host", "smtp.gmail.com");
    }

    /** @return Cổng SMTP ({@code mail.port}), mặc định {@code 587} (STARTTLS). */
    public static int getMailPort() {
        return getInt("mail.port", 587);
    }

    /** @return Địa chỉ email gửi đi ({@code mail.user}). */
    public static String getMailUser() {
        return get("mail.user", "");
    }

    /** @return Mật khẩu ứng dụng SMTP ({@code mail.password}). */
    public static String getMailPassword() {
        return get("mail.password", "");
    }

    /**
     * Kiểm tra xem cấu hình SMTP Email đã được điền giá trị thực hay chưa.
     *
     * @return {@code true} nếu đã cấu hình đủ host, user và password hợp lệ.
     */
    public static boolean isMailConfigured() {
        String host = getMailHost();
        String user = getMailUser();
        String pass = getMailPassword();
        return !host.isEmpty()
                && !user.isEmpty()
                && !pass.isEmpty()
                && !user.equalsIgnoreCase("your.email@gmail.com")
                && !pass.startsWith("YOUR_");
    }

    // -------------------------------------------------------------------------
    // Nhóm cấu hình LLM API
    // -------------------------------------------------------------------------

    /** @return Endpoint Chat Completions của LLM ({@code llm.api.url}). */
    public static String getLlmApiUrl() {
        return get("llm.api.url", "");
    }

    /** @return API Key của dịch vụ LLM ({@code llm.api.key}). */
    public static String getLlmApiKey() {
        return get("llm.api.key", "");
    }

    /** @return Tên model LLM ({@code llm.model}), mặc định {@code gemini-3.5-flash-lite}. */
    public static String getLlmModel() {
        return get("llm.model", "gemini-3.5-flash-lite");
    }

    /**
     * Kiểm tra xem cấu hình LLM API đã được điền giá trị thực hay chưa.
     *
     * @return {@code true} nếu đã cấu hình đủ URL, API Key và tên model.
     */
    public static boolean isLlmConfigured() {
        String url = getLlmApiUrl();
        String key = getLlmApiKey();
        String model = getLlmModel();
        return !url.isEmpty()
                && !key.isEmpty()
                && !model.isEmpty()
                && !key.startsWith("YOUR_");
    }
}
