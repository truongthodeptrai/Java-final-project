package user.service;

import common.ConfigManager;
import server.SocketProtocol;

import javax.swing.SwingUtilities;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * TCP Socket client cho phân hệ Người dùng (User App) kết nối tới {@link server.ChatServer}.
 *
 * <p>Đặc điểm thiết kế theo quy chuẩn ChatConnect:
 * <ul>
 *   <li>Đọc cấu hình {@code server.host} và {@code server.port} động từ {@link ConfigManager}.</li>
 *   <li>Lắng nghe gói tin JSON 1 dòng trên một luồng nền (daemon thread) riêng, không bao giờ chặn Swing EDT.</li>
 *   <li>Mọi callback trả về giao diện đều được điều phối an toàn trên {@link SwingUtilities#invokeLater(Runnable)}.</li>
 *   <li>Tự động duy trì bộ nhớ đệm danh sách {@code userId} đang online (U6a, U8).</li>
 *   <li>Đóng kết nối sạch sẽ khi người dùng đăng xuất ({@link #disconnect()} / {@link #close()}).</li>
 * </ul>
 */
public class ChatClient implements AutoCloseable {

    private static final int CONNECT_TIMEOUT_MS = 5_000;

    /**
     * Giao diện lắng nghe các sự kiện thời gian thực từ {@link ChatClient}.
     * Toàn bộ các phương thức callback đều được đảm bảo thực thi trên Swing Event Dispatch Thread (EDT).
     */
    public interface ChatEventListener {
        /** Được gọi ngay sau khi kết nối TCP và gửi gói AUTH thành công. */
        default void onConnected() {}

        /** Được gọi khi nhận danh sách đầy đủ các {@code userId} đang trực tuyến. */
        default void onOnlineList(Set<Long> onlineUserIds) {}

        /** Được gọi khi một người dùng chuyển trạng thái online/offline (U6a, U8). */
        default void onPresenceUpdate(long userId, String username, String fullName, boolean online) {}

        /** Được gọi khi nhận tin nhắn 1-1 thời gian thực (U11a). */
        default void onPrivateMessage(SocketProtocol.Packet packet) {}

        /** Được gọi khi nhận tin nhắn nhóm thời gian thực (U12f, U12g). */
        default void onGroupMessage(SocketProtocol.Packet packet) {}

        /** Được gọi khi nhận sự kiện kết bạn / chấp nhận / từ chối / hủy / block (U6–U7). */
        default void onFriendEvent(SocketProtocol.Packet packet) {}

        /** Được gọi khi nhận sự kiện thay đổi nhóm chat (U12). */
        default void onGroupEvent(SocketProtocol.Packet packet) {}

        /** Được gọi khi Server gửi lệnh buộc đăng xuất ({@code FORCE_LOGOUT}). */
        default void onForceLogout(String reason) {}

        /** Được gọi khi mất kết nối bất thường tới máy chủ (không gọi khi người dùng chủ động đăng xuất). */
        default void onDisconnected(String reason) {}

        /** Callback tổng quát cho mọi gói tin nhận được (tùy chọn ghi đè). */
        default void onPacketReceived(SocketProtocol.Packet packet) {}
    }

    private final CopyOnWriteArrayList<ChatEventListener> listeners = new CopyOnWriteArrayList<>();
    private final Set<Long> onlineUserIds = ConcurrentHashMap.newKeySet();
    private final Object writeLock = new Object();
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private final AtomicBoolean manualDisconnect = new AtomicBoolean(false);
    private final AtomicBoolean forcedLogout = new AtomicBoolean(false);

    private volatile Socket socket;
    private volatile BufferedReader reader;
    private volatile BufferedWriter writer;
    private volatile Thread readerThread;

    private volatile long currentUserId;
    private volatile String currentUsername;
    private volatile String currentFullName;
    private volatile String host;
    private volatile int port;

    /**
     * Đăng ký một listener nhận sự kiện thời gian thực trên Swing EDT.
     */
    public void addListener(ChatEventListener listener) {
        if (listener != null) {
            listeners.addIfAbsent(listener);
        }
    }

    /**
     * Hủy đăng ký listener (nên gọi khi đóng dialog/frame để tránh rò rỉ bộ nhớ).
     */
    public void removeListener(ChatEventListener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    /**
     * Xóa toàn bộ listener đã đăng ký.
     */
    public void clearListeners() {
        listeners.clear();
    }

    /**
     * Kết nối tới {@link server.ChatServer} theo cấu hình {@code server.host} và {@code server.port}
     * trong {@code config.properties}, sau đó gửi gói {@code AUTH}.
     *
     * <p>Lưu ý: Nên gọi trên luồng nền ({@code SwingWorker} hoặc thread riêng), không gọi trực tiếp trên Swing EDT.
     *
     * @param userId   ID người dùng hiện tại trong bảng {@code users}.
     * @param username tên đăng nhập.
     * @param fullName họ tên hiển thị.
     * @throws IOException nếu không thể kết nối tới máy chủ Socket.
     */
    public void connect(long userId, String username, String fullName) throws IOException {
        connect(ConfigManager.getServerHost(), ConfigManager.getServerPort(), userId, username, fullName);
    }

    /**
     * Kết nối tới {@link server.ChatServer} theo địa chỉ {@code host:port} chỉ định và gửi gói {@code AUTH}.
     *
     * @param host     địa chỉ máy chủ Socket.
     * @param port     cổng TCP máy chủ Socket.
     * @param userId   ID người dùng hiện tại ({@code > 0}).
     * @param username tên đăng nhập.
     * @param fullName họ tên hiển thị.
     * @throws IOException nếu kết nối hoặc gửi gói xác thực thất bại.
     */
    public void connect(String host, int port, long userId, String username, String fullName) throws IOException {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId phải lớn hơn 0.");
        }

        // Nếu đang có phiên cũ thì đóng sạch trước khi mở phiên mới
        if (connected.get()) {
            disconnect();
        }

        manualDisconnect.set(false);
        forcedLogout.set(false);
        onlineUserIds.clear();

        this.host = (host == null || host.isBlank()) ? "localhost" : host.trim();
        this.port = port;
        this.currentUserId = userId;
        this.currentUsername = username;
        this.currentFullName = fullName;

        Socket newSocket = new Socket();
        try {
            newSocket.setTcpNoDelay(true);
            newSocket.setKeepAlive(true);
            newSocket.connect(new InetSocketAddress(this.host, this.port), CONNECT_TIMEOUT_MS);

            BufferedReader newReader = new BufferedReader(
                    new InputStreamReader(newSocket.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter newWriter = new BufferedWriter(
                    new OutputStreamWriter(newSocket.getOutputStream(), StandardCharsets.UTF_8));

            this.socket = newSocket;
            this.reader = newReader;
            this.writer = newWriter;
            this.connected.set(true);

            // Gửi gói tin AUTH ngay sau khi kết nối TCP
            SocketProtocol.Packet authPacket = SocketProtocol.auth(userId, username, fullName);
            if (!sendPacket(authPacket)) {
                throw new IOException("Không thể gửi gói xác thực AUTH tới máy chủ.");
            }

            startReaderThread(newReader, userId);
            dispatchOnEdt(ChatEventListener::onConnected);
        } catch (IOException e) {
            this.connected.set(false);
            closeSocketQuietly(newSocket);
            this.socket = null;
            this.reader = null;
            this.writer = null;
            throw e;
        }
    }

    /**
     * Khởi chạy luồng nền chuyên đọc dữ liệu JSON từng dòng từ máy chủ.
     */
    private void startReaderThread(BufferedReader activeReader, long userId) {
        Thread thread = new Thread(() -> readLoop(activeReader), "ChatClient-Reader-" + userId);
        thread.setDaemon(true);
        this.readerThread = thread;
        thread.start();
    }

    private void readLoop(BufferedReader activeReader) {
        String disconnectReason = "Máy chủ đã đóng kết nối.";
        try {
            String line;
            while (connected.get() && (line = activeReader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                SocketProtocol.Packet packet = SocketProtocol.fromJson(line);
                if (packet == null) {
                    continue;
                }
                processIncomingPacket(packet);
            }
        } catch (SocketException e) {
            if (!manualDisconnect.get() && !forcedLogout.get()) {
                disconnectReason = "Mất kết nối tới máy chủ chat: " + e.getMessage();
            }
        } catch (IOException e) {
            if (!manualDisconnect.get() && !forcedLogout.get()) {
                disconnectReason = "Lỗi đọc dữ liệu từ máy chủ chat: " + e.getMessage();
            }
        } finally {
            boolean wasConnected = connected.getAndSet(false);
            onlineUserIds.clear();
            closeResourcesQuietly();

            if (wasConnected && !manualDisconnect.get() && !forcedLogout.get()) {
                final String finalReason = disconnectReason;
                dispatchOnEdt(listener -> listener.onDisconnected(finalReason));
            }
        }
    }

    /**
     * Cập nhật trạng thái nội bộ (online cache) và đẩy sự kiện về UI qua {@link SwingUtilities#invokeLater(Runnable)}.
     */
    private void processIncomingPacket(SocketProtocol.Packet packet) {
        switch (packet.getType()) {
            case ONLINE_LIST: {
                onlineUserIds.clear();
                if (packet.getOnlineUserIds() != null) {
                    onlineUserIds.addAll(packet.getOnlineUserIds());
                }
                Set<Long> snapshot = Collections.unmodifiableSet(new LinkedHashSet<>(onlineUserIds));
                dispatchOnEdt(listener -> {
                    listener.onPacketReceived(packet);
                    listener.onOnlineList(snapshot);
                });
                break;
            }

            case PRESENCE_UPDATE: {
                Long uid = packet.getUserId();
                boolean isOnline = packet.isOnline();
                if (uid != null) {
                    if (isOnline) {
                        onlineUserIds.add(uid);
                    } else {
                        onlineUserIds.remove(uid);
                    }
                    final long userIdValue = uid;
                    final String uname = packet.getUsername();
                    final String fname = packet.getFullName();
                    dispatchOnEdt(listener -> {
                        listener.onPacketReceived(packet);
                        listener.onPresenceUpdate(userIdValue, uname, fname, isOnline);
                    });
                }
                break;
            }

            case CHAT_PRIVATE:
                dispatchOnEdt(listener -> {
                    listener.onPacketReceived(packet);
                    listener.onPrivateMessage(packet);
                });
                break;

            case CHAT_GROUP:
                dispatchOnEdt(listener -> {
                    listener.onPacketReceived(packet);
                    listener.onGroupMessage(packet);
                });
                break;

            case FRIEND_EVENT:
                dispatchOnEdt(listener -> {
                    listener.onPacketReceived(packet);
                    listener.onFriendEvent(packet);
                });
                break;

            case GROUP_EVENT:
                dispatchOnEdt(listener -> {
                    listener.onPacketReceived(packet);
                    listener.onGroupEvent(packet);
                });
                break;

            case FORCE_LOGOUT: {
                forcedLogout.set(true);
                connected.set(false);
                onlineUserIds.clear();
                closeResourcesQuietly();
                final String reason = (packet.getReason() != null && !packet.getReason().isBlank())
                        ? packet.getReason()
                        : "Phiên đăng nhập của bạn đã kết thúc.";
                dispatchOnEdt(listener -> {
                    listener.onPacketReceived(packet);
                    listener.onForceLogout(reason);
                });
                break;
            }

            default:
                dispatchOnEdt(listener -> listener.onPacketReceived(packet));
                break;
        }
    }

    /**
     * Điều phối callback cho mọi {@link ChatEventListener} trên Swing Event Dispatch Thread.
     */
    private void dispatchOnEdt(ListenerAction action) {
        if (listeners.isEmpty()) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            for (ChatEventListener listener : listeners) {
                try {
                    action.accept(listener);
                } catch (Throwable t) {
                    System.err.println("[ChatClient] Lỗi khi xử lý callback UI: " + t.getMessage());
                }
            }
        });
    }

    @FunctionalInterface
    private interface ListenerAction {
        void accept(ChatEventListener listener);
    }

    // -------------------------------------------------------------------------
    // Gửi gói tin tới ChatServer (an toàn đa luồng)
    // -------------------------------------------------------------------------

    /**
     * Gửi một {@link SocketProtocol.Packet} lên máy chủ dưới dạng 1 dòng JSON UTF-8.
     *
     * @param packet gói tin cần gửi.
     * @return {@code true} nếu gửi thành công; {@code false} nếu chưa kết nối hoặc lỗi I/O.
     */
    public boolean sendPacket(SocketProtocol.Packet packet) {
        if (packet == null || !connected.get()) {
            return false;
        }
        String jsonLine = SocketProtocol.toJson(packet);
        synchronized (writeLock) {
            BufferedWriter activeWriter = this.writer;
            Socket activeSocket = this.socket;
            if (!connected.get() || activeWriter == null || activeSocket == null || activeSocket.isClosed()) {
                return false;
            }
            try {
                activeWriter.write(jsonLine);
                activeWriter.write('\n');
                activeWriter.flush();
                return true;
            } catch (IOException e) {
                return false;
            }
        }
    }

    /**
     * Gửi tin nhắn 1-1 thời gian thực ({@code CHAT_PRIVATE}) tới {@code recipientId}.
     */
    public boolean sendPrivateMessage(Long messageId, long recipientId, String content, String timestamp) {
        String senderName = resolveCurrentDisplayName();
        SocketProtocol.Packet packet = SocketProtocol.chatPrivate(
                messageId, currentUserId, senderName, recipientId, content, timestamp);
        return sendPacket(packet);
    }

    /**
     * Gửi tin nhắn nhóm thời gian thực ({@code CHAT_GROUP}) — hỗ trợ cả tin nhắn thường và E2EE.
     */
    public boolean sendGroupMessage(Long messageId, long groupId, String groupName, String content,
                                    boolean encrypted, String iv, Integer keyVersion, String timestamp) {
        String senderName = resolveCurrentDisplayName();
        SocketProtocol.Packet packet = SocketProtocol.chatGroup(
                messageId, currentUserId, senderName, groupId, groupName,
                content, encrypted, iv, keyVersion, timestamp);
        return sendPacket(packet);
    }

    /**
     * Gửi sự kiện bạn bè ({@code FRIEND_EVENT}) tới {@code recipientId}.
     */
    public boolean sendFriendEvent(long recipientId, String action) {
        SocketProtocol.Packet packet = SocketProtocol.friendEvent(
                currentUserId, currentUsername, currentFullName, recipientId, action);
        return sendPacket(packet);
    }

    /**
     * Gửi sự kiện nhóm ({@code GROUP_EVENT}) tới các thành viên liên quan.
     */
    public boolean sendGroupEvent(long groupId, String groupName, String action,
                                  List<Long> targetUserIds, String content) {
        SocketProtocol.Packet packet = SocketProtocol.groupEvent(
                currentUserId, groupId, groupName, action, targetUserIds, content);
        packet.setSenderName(resolveCurrentDisplayName());
        return sendPacket(packet);
    }

    /**
     * Yêu cầu máy chủ gửi lại danh sách người dùng đang trực tuyến ({@code ONLINE_LIST}).
     */
    public boolean requestOnlineList() {
        return sendPacket(new SocketProtocol.Packet(SocketProtocol.EventType.ONLINE_LIST));
    }

    // -------------------------------------------------------------------------
    // Trạng thái & Ngắt kết nối sạch khi đăng xuất
    // -------------------------------------------------------------------------

    /**
     * @return {@code true} nếu đang kết nối TCP ổn định tới máy chủ.
     */
    public boolean isConnected() {
        Socket s = this.socket;
        return connected.get() && s != null && s.isConnected() && !s.isClosed();
    }

    /**
     * Kiểm tra một người dùng có đang trực tuyến theo dữ liệu realtime nhận từ Server hay không.
     */
    public boolean isUserOnline(long userId) {
        return onlineUserIds.contains(userId);
    }

    /**
     * @return bản sao chỉ đọc tập hợp các {@code userId} đang trực tuyến.
     */
    public Set<Long> getOnlineUserIds() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(onlineUserIds));
    }

    public long getCurrentUserId() {
        return currentUserId;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    /**
     * Đóng kết nối TCP sạch sẽ khi người dùng đăng xuất hoặc thoát ứng dụng.
     * An toàn gọi lặp lại nhiều lần và từ mọi luồng (kể cả Swing EDT).
     */
    public void disconnect() {
        manualDisconnect.set(true);
        connected.set(false);
        onlineUserIds.clear();
        closeResourcesQuietly();

        Thread rt = this.readerThread;
        if (rt != null && rt != Thread.currentThread()) {
            rt.interrupt();
        }
        this.readerThread = null;
    }

    @Override
    public void close() {
        disconnect();
    }

    private void closeResourcesQuietly() {
        synchronized (writeLock) {
            BufferedWriter w = this.writer;
            this.writer = null;
            if (w != null) {
                try {
                    w.close();
                } catch (IOException ignored) {
                }
            }
        }

        BufferedReader r = this.reader;
        this.reader = null;
        if (r != null) {
            try {
                r.close();
            } catch (IOException ignored) {
            }
        }

        Socket s = this.socket;
        this.socket = null;
        closeSocketQuietly(s);
    }

    private static void closeSocketQuietly(Socket s) {
        if (s != null && !s.isClosed()) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    private String resolveCurrentDisplayName() {
        if (currentFullName != null && !currentFullName.isBlank()) {
            return currentFullName;
        }
        if (currentUsername != null && !currentUsername.isBlank()) {
            return currentUsername;
        }
        return "User #" + currentUserId;
    }
}
