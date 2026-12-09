package user.service;

import user.dao.UserAuthDAO;

import java.security.PrivateKey;

/**
 * Lưu trữ phiên làm việc hiện tại của người dùng sau khi đăng nhập thành công (U5).
 *
 * <p>Giữ tập trung:
 * <ul>
 *   <li>Thông tin người dùng hiện tại ({@link UserAuthDAO.UserRecord}) từ PostgreSQL.</li>
 *   <li>{@link PrivateKey} RSA-2048 đã được giải mã vào bộ nhớ (phục vụ U4 và E2EE nhóm U12g).</li>
 *   <li>Kết nối thời gian thực {@link ChatClient} tới {@link server.ChatServer}.</li>
 * </ul>
 */
public final class UserSession {

    private static final UserSession INSTANCE = new UserSession();

    private volatile UserAuthDAO.UserRecord currentUser;
    private volatile PrivateKey privateKey;
    private volatile ChatClient chatClient;

    private UserSession() {
    }

    /**
     * @return thực thể duy nhất của {@link UserSession} trong tiến trình User App.
     */
    public static UserSession getInstance() {
        return INSTANCE;
    }

    /**
     * Khởi tạo phiên làm việc mới sau khi đăng nhập thành công.
     * Nếu trước đó còn {@link ChatClient} cũ đang mở thì tự động đóng sạch.
     */
    public synchronized void startSession(
            UserAuthDAO.UserRecord user,
            PrivateKey unlockedPrivateKey,
            ChatClient client
    ) {
        if (this.chatClient != null && this.chatClient != client) {
            this.chatClient.clearListeners();
            this.chatClient.disconnect();
        }
        this.currentUser = user;
        this.privateKey = unlockedPrivateKey;
        this.chatClient = client;
        GroupEncryptionService.getInstance().clearCache();
    }

    /**
     * Cập nhật lại thông tin hồ sơ người dùng sau khi chỉnh sửa (U2) hoặc đổi mật khẩu (U4).
     */
    public synchronized void setCurrentUser(UserAuthDAO.UserRecord user) {
        this.currentUser = user;
    }

    /**
     * Cập nhật {@link PrivateKey} trong phiên (ví dụ sau khi đổi mật khẩu U4).
     */
    public synchronized void setPrivateKey(PrivateKey privateKey) {
        this.privateKey = privateKey;
    }

    /**
     * Cập nhật {@link ChatClient} của phiên hiện tại.
     */
    public synchronized void setChatClient(ChatClient client) {
        if (this.chatClient != null && this.chatClient != client) {
            this.chatClient.clearListeners();
            this.chatClient.disconnect();
        }
        this.chatClient = client;
    }

    public UserAuthDAO.UserRecord getCurrentUser() {
        return currentUser;
    }

    public long getCurrentUserId() {
        UserAuthDAO.UserRecord u = currentUser;
        return u != null ? u.getId() : -1L;
    }

    public String getCurrentUsername() {
        UserAuthDAO.UserRecord u = currentUser;
        return u != null ? u.getUsername() : null;
    }

    public String getCurrentFullName() {
        UserAuthDAO.UserRecord u = currentUser;
        return u != null ? u.getFullName() : null;
    }

    public PrivateKey getPrivateKey() {
        return privateKey;
    }

    public ChatClient getChatClient() {
        return chatClient;
    }

    public boolean isLoggedIn() {
        UserAuthDAO.UserRecord u = currentUser;
        return u != null && u.getId() > 0;
    }

    public boolean isSocketConnected() {
        ChatClient client = chatClient;
        return client != null && client.isConnected();
    }

    /**
     * Kết thúc phiên làm việc: ngắt kết nối Socket sạch sẽ và xóa toàn bộ dữ liệu nhạy cảm khỏi bộ nhớ.
     */
    public synchronized void clear() {
        ChatClient client = this.chatClient;
        this.chatClient = null;
        this.privateKey = null;
        this.currentUser = null;
        GroupEncryptionService.getInstance().clearCache();

        if (client != null) {
            client.clearListeners();
            client.disconnect();
        }
    }

    /**
     * Bí danh dễ đọc cho {@link #clear()} khi người dùng bấm Đăng xuất.
     */
    public void logout() {
        clear();
    }
}
