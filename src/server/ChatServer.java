package server;

import common.ConfigManager;
import common.DBConnection;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Máy chủ TCP Socket thời gian thực của hệ thống ChatConnect.
 *
 * <p>Chức năng chính:
 * <ul>
 *   <li>Quản lý danh sách người dùng đang trực tuyến qua {@code ConcurrentHashMap<Long, ClientHandler>}.</li>
 *   <li>Broadcast trạng thái {@code PRESENCE_UPDATE} (online/offline) và gửi {@code ONLINE_LIST} (U6a, U8).</li>
 *   <li>Chuyển tiếp tin nhắn 1-1 ({@code CHAT_PRIVATE}) và tin nhắn nhóm ({@code CHAT_GROUP}, lấy danh sách
 *       thành viên nhóm từ PostgreSQL qua {@link DBConnection}) (U11a, U12f).</li>
 *   <li>Chuyển tiếp các sự kiện bạn bè ({@code FRIEND_EVENT}), sự kiện nhóm ({@code GROUP_EVENT})
 *       và lệnh buộc đăng xuất ({@code FORCE_LOGOUT}).</li>
 *   <li>Cung cấp hàm {@link #main(String[])} độc lập để đóng gói {@code server.jar}, đồng thời cung cấp
 *       {@link #ensureLocalServerRunning()} để User App tự khởi chạy server nhúng khi {@code server.host=localhost}
 *       và cổng chưa mở.</li>
 * </ul>
 */
public class ChatServer {

    private static final int PORT_PROBE_TIMEOUT_MS = 400;
    private static final Object EMBEDDED_LOCK = new Object();
    private static volatile ChatServer embeddedServer;
    private static volatile boolean embeddedShutdownHookRegistered;

    private final int port;
    private final boolean daemonMode;
    private final ConcurrentHashMap<Long, ClientHandler> onlineClients = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(false);

    private volatile ServerSocket serverSocket;
    private volatile ExecutorService clientExecutor;
    private volatile Thread acceptThread;

    /**
     * Tạo {@link ChatServer} sử dụng cổng cấu hình trong {@code config.properties} ({@code server.port}).
     */
    public ChatServer() {
        this(ConfigManager.getServerPort(), false);
    }

    /**
     * Tạo {@link ChatServer} với cổng chỉ định ở chế độ độc lập (non-daemon).
     *
     * @param port cổng TCP lắng nghe (ví dụ {@code 5555}, hoặc {@code 0} để hệ điều hành tự chọn cổng trống).
     */
    public ChatServer(int port) {
        this(port, false);
    }

    /**
     * Tạo {@link ChatServer} với cổng và chế độ luồng daemon chỉ định.
     *
     * @param port       cổng TCP lắng nghe.
     * @param daemonMode {@code true} khi chạy nhúng bên trong User App để không cản trở JVM thoát.
     */
    public ChatServer(int port, boolean daemonMode) {
        this.port = port;
        this.daemonMode = daemonMode;
    }

    /**
     * Khởi chạy máy chủ ở chế độ đồng bộ (blocking) trên luồng hiện tại — dùng cho {@code server.jar}.
     *
     * @throws IOException nếu không mở được cổng TCP.
     */
    public void start() throws IOException {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress(port));
            clientExecutor = createClientExecutor();
        } catch (IOException e) {
            running.set(false);
            throw e;
        }

        acceptLoop();
    }

    /**
     * Khởi chạy máy chủ bất đồng bộ trên luồng nền và chỉ trả về sau khi {@link ServerSocket} đã bind thành công.
     *
     * @throws IOException nếu cổng đã bị chiếm hoặc không thể lắng nghe.
     */
    public void startAsync() throws IOException {
        if (running.get()) {
            return;
        }

        CountDownLatch boundLatch = new CountDownLatch(1);
        AtomicReference<IOException> bindError = new AtomicReference<>();

        Thread thread = new Thread(() -> {
            if (!running.compareAndSet(false, true)) {
                boundLatch.countDown();
                return;
            }
            try {
                serverSocket = new ServerSocket();
                serverSocket.setReuseAddress(true);
                serverSocket.bind(new InetSocketAddress(port));
                clientExecutor = createClientExecutor();
            } catch (IOException e) {
                running.set(false);
                bindError.set(e);
                boundLatch.countDown();
                return;
            }
            boundLatch.countDown();
            acceptLoop();
        }, "ChatServer-Accept-" + port);

        thread.setDaemon(daemonMode);
        this.acceptThread = thread;
        thread.start();

        try {
            boundLatch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Bị gián đoạn khi chờ ChatServer mở cổng " + port, e);
        }

        if (bindError.get() != null) {
            throw bindError.get();
        }
        if (!running.get()) {
            throw new IOException("Không thể khởi động ChatServer trên cổng " + port);
        }
    }

    /**
     * Vòng lặp chấp nhận kết nối TCP mới và giao mỗi client cho một {@link ClientHandler} trên thread riêng.
     */
    private void acceptLoop() {
        System.out.println("[ChatServer] Đang lắng nghe kết nối TCP tại cổng " + getPort()
                + (daemonMode ? " (chế độ nhúng)" : " (chế độ độc lập)"));
        try {
            while (running.get()) {
                Socket clientSocket = serverSocket.accept();
                if (!running.get()) {
                    try {
                        clientSocket.close();
                    } catch (IOException ignored) {
                    }
                    break;
                }
                ClientHandler handler = new ClientHandler(clientSocket, this);
                ExecutorService executor = this.clientExecutor;
                if (executor != null && !executor.isShutdown()) {
                    executor.submit(handler);
                } else {
                    handler.close();
                }
            }
        } catch (SocketException ignored) {
            // Bình thường khi stop() đóng ServerSocket
        } catch (IOException e) {
            if (running.get()) {
                System.err.println("[ChatServer] Lỗi trong vòng lặp accept: " + e.getMessage());
            }
        } finally {
            stop();
        }
    }

    /**
     * Dừng máy chủ an toàn, ngắt toàn bộ client đang kết nối và giải phóng cổng TCP.
     */
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            closeServerSocketQuietly();
            return;
        }

        closeServerSocketQuietly();

        List<ClientHandler> activeHandlers = new ArrayList<>(onlineClients.values());
        onlineClients.clear();
        for (ClientHandler handler : activeHandlers) {
            handler.close();
        }

        ExecutorService executor = this.clientExecutor;
        if (executor != null) {
            executor.shutdownNow();
        }

        System.out.println("[ChatServer] Đã dừng máy chủ tại cổng " + port + ".");
    }

    private void closeServerSocketQuietly() {
        ServerSocket ss = this.serverSocket;
        if (ss != null && !ss.isClosed()) {
            try {
                ss.close();
            } catch (IOException ignored) {
            }
        }
    }

    private ExecutorService createClientExecutor() {
        AtomicInteger counter = new AtomicInteger(1);
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, "ChatServer-Client-" + counter.getAndIncrement());
            t.setDaemon(daemonMode);
            return t;
        };
        return Executors.newCachedThreadPool(factory);
    }

    public boolean isRunning() {
        return running.get() && serverSocket != null && !serverSocket.isClosed();
    }

    /**
     * @return cổng thực tế mà máy chủ đang lắng nghe (hữu ích khi khởi tạo với {@code port = 0}).
     */
    public int getPort() {
        ServerSocket ss = this.serverSocket;
        return (ss != null && ss.isBound()) ? ss.getLocalPort() : this.port;
    }

    /**
     * @return bản sao danh sách các {@code userId} đang trực tuyến.
     */
    public List<Long> getOnlineUserIds() {
        return new ArrayList<>(onlineClients.keySet());
    }

    /**
     * @return số lượng người dùng đang trực tuyến.
     */
    public int getOnlineCount() {
        return onlineClients.size();
    }

    /**
     * Kiểm tra một {@code userId} có đang kết nối trực tuyến hay không.
     */
    public boolean isUserOnline(long userId) {
        return onlineClients.containsKey(userId);
    }

    // -------------------------------------------------------------------------
    // Quản lý phiên Client & Trạng thái hiện diện (Presence)
    // -------------------------------------------------------------------------

    /**
     * Đăng ký một {@link ClientHandler} sau khi xác thực thành công.
     * Nếu cùng {@code userId} đang có phiên cũ, phiên cũ sẽ nhận {@code FORCE_LOGOUT} và bị đóng sạch.
     */
    void registerClient(ClientHandler handler) {
        Long userId = handler.getAuthenticatedUserId();
        if (userId == null || userId <= 0) {
            return;
        }

        ClientHandler previous = onlineClients.put(userId, handler);
        if (previous != null && previous != handler) {
            previous.forceDisconnect("Tài khoản của bạn vừa được đăng nhập ở một phiên khác.");
        }

        // 1. Gửi danh sách toàn bộ user đang online cho client vừa kết nối
        handler.sendPacket(SocketProtocol.onlineList(getOnlineUserIds()));

        // 2. Broadcast trạng thái ONLINE của user này tới tất cả client đang online khác
        broadcastPresence(userId, handler.getUsername(), handler.getFullName(), true, userId);

        System.out.println("[ChatServer] User ONLINE: id=" + userId
                + (handler.getUsername() != null ? " (" + handler.getUsername() + ")" : "")
                + " | Tổng online=" + onlineClients.size());
    }

    /**
     * Gỡ bỏ {@link ClientHandler} khi ngắt kết nối.
     * Dùng {@code onlineClients.remove(userId, handler)} để đảm bảo phiên cũ bị đá không vô tình xóa phiên mới.
     */
    void unregisterClient(ClientHandler handler) {
        Long userId = handler.getAuthenticatedUserId();
        if (userId == null) {
            return;
        }

        boolean removed = onlineClients.remove(userId, handler);
        if (removed) {
            broadcastPresence(userId, handler.getUsername(), handler.getFullName(), false, userId);
            System.out.println("[ChatServer] User OFFLINE: id=" + userId
                    + (handler.getUsername() != null ? " (" + handler.getUsername() + ")" : "")
                    + " | Tổng online=" + onlineClients.size());
        }
    }

    /**
     * Broadcast gói tin {@code PRESENCE_UPDATE} tới mọi client đang online (trừ {@code excludeUserId} nếu có).
     */
    public void broadcastPresence(long userId, String username, String fullName,
                                  boolean online, Long excludeUserId) {
        SocketProtocol.Packet presence = SocketProtocol.presenceUpdate(userId, username, fullName, online);
        String json = SocketProtocol.toJson(presence);
        for (ConcurrentHashMap.Entry<Long, ClientHandler> entry : onlineClients.entrySet()) {
            if (excludeUserId != null && excludeUserId.equals(entry.getKey())) {
                continue;
            }
            entry.getValue().sendRawJson(json);
        }
    }

    /**
     * Buộc một người dùng đang online phải đăng xuất ngay lập tức (ví dụ khi Admin khóa tài khoản).
     *
     * @param userId ID người dùng cần buộc đăng xuất.
     * @param reason thông điệp giải thích gửi tới client.
     * @return {@code true} nếu người dùng đang online và đã gửi lệnh {@code FORCE_LOGOUT}.
     */
    public boolean forceLogoutUser(long userId, String reason) {
        ClientHandler handler = onlineClients.get(userId);
        if (handler == null) {
            return false;
        }
        handler.forceDisconnect(reason != null && !reason.isBlank()
                ? reason
                : "Phiên đăng nhập của bạn đã bị kết thúc bởi hệ thống.");
        return true;
    }

    // -------------------------------------------------------------------------
    // Định tuyến tin nhắn & sự kiện thời gian thực
    // -------------------------------------------------------------------------

    /**
     * Chuyển tiếp tin nhắn 1-1 ({@code CHAT_PRIVATE}) tới người nhận nếu đang online.
     */
    public void routePrivateMessage(SocketProtocol.Packet packet) {
        if (packet == null || packet.getRecipientId() == null) {
            return;
        }
        sendToUser(packet.getRecipientId(), packet);
    }

    /**
     * Chuyển tiếp tin nhắn nhóm ({@code CHAT_GROUP}) tới tất cả thành viên khác đang online trong nhóm.
     * Danh sách thành viên nhóm được truy vấn trực tiếp từ bảng {@code group_members} qua {@link DBConnection}.
     */
    public void routeGroupMessage(SocketProtocol.Packet packet) {
        if (packet == null || packet.getGroupId() == null) {
            return;
        }

        Long senderId = packet.getSenderId();
        List<Long> memberIds = fetchGroupMemberIds(packet.getGroupId());

        // Fallback an toàn nếu DB không có dữ liệu nhóm (ví dụ khi test độc lập) và gói tin có danh sách targetUserIds
        if (memberIds.isEmpty() && packet.getTargetUserIds() != null && !packet.getTargetUserIds().isEmpty()) {
            memberIds = packet.getTargetUserIds();
        }

        if (memberIds.isEmpty()) {
            return;
        }

        String json = SocketProtocol.toJson(packet);
        for (Long memberId : memberIds) {
            if (memberId == null || memberId.equals(senderId)) {
                continue;
            }
            ClientHandler target = onlineClients.get(memberId);
            if (target != null) {
                target.sendRawJson(json);
            }
        }
    }

    /**
     * Chuyển tiếp sự kiện bạn bè ({@code FRIEND_EVENT}) tới người nhận nếu đang online.
     */
    public void routeFriendEvent(SocketProtocol.Packet packet) {
        if (packet == null || packet.getRecipientId() == null) {
            return;
        }
        sendToUser(packet.getRecipientId(), packet);
    }

    /**
     * Chuyển tiếp sự kiện nhóm ({@code GROUP_EVENT}) tới mọi thành viên nhóm từ DB
     * hợp nhất với {@code targetUserIds} (hữu ích khi thành viên vừa bị xóa khỏi {@code group_members}
     * vẫn cần nhận thông báo thời gian thực để cập nhật giao diện).
     */
    public void routeGroupEvent(SocketProtocol.Packet packet) {
        if (packet == null) {
            return;
        }

        Set<Long> recipients = new LinkedHashSet<>();
        if (packet.getGroupId() != null) {
            recipients.addAll(fetchGroupMemberIds(packet.getGroupId()));
        }
        if (packet.getTargetUserIds() != null) {
            recipients.addAll(packet.getTargetUserIds());
        }
        if (packet.getRecipientId() != null) {
            recipients.add(packet.getRecipientId());
        }

        if (packet.getSenderId() != null) {
            recipients.remove(packet.getSenderId());
        }

        if (recipients.isEmpty()) {
            return;
        }

        String json = SocketProtocol.toJson(packet);
        for (Long recipientId : recipients) {
            if (recipientId == null) {
                continue;
            }
            ClientHandler target = onlineClients.get(recipientId);
            if (target != null) {
                target.sendRawJson(json);
            }
        }
    }

    /**
     * Gửi trực tiếp một gói tin tới một {@code userId} nếu người dùng đang online.
     *
     * @return {@code true} nếu người dùng đang online và gửi thành công; ngược lại {@code false}.
     */
    public boolean sendToUser(long userId, SocketProtocol.Packet packet) {
        ClientHandler target = onlineClients.get(userId);
        if (target == null) {
            return false;
        }
        return target.sendPacket(packet);
    }

    /**
     * Truy vấn danh sách {@code user_id} thành viên của một nhóm chat từ PostgreSQL thông qua {@link DBConnection}.
     *
     * @param groupId mã nhóm trong bảng {@code chat_groups}.
     * @return danh sách {@code user_id} thành viên (rỗng nếu không có hoặc DB không khả dụng).
     */
    protected List<Long> fetchGroupMemberIds(long groupId) {
        List<Long> memberIds = new ArrayList<>();
        String sql = "SELECT user_id FROM group_members WHERE group_id = ?";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    memberIds.add(rs.getLong("user_id"));
                }
            }
        } catch (SQLException | RuntimeException e) {
            System.err.println("[ChatServer] Không thể tải danh sách thành viên nhóm groupId="
                    + groupId + " từ DB: " + e.getMessage());
        }
        return memberIds;
    }

    // -------------------------------------------------------------------------
    // Tự khởi chạy Server nhúng trên localhost (PRD Mục 2)
    // -------------------------------------------------------------------------

    /**
     * Đảm bảo {@link ChatServer} đang sẵn sàng khi cấu hình {@code server.host} là máy cục bộ
     * ({@code localhost} / {@code 127.0.0.1}) và cổng {@code server.port} chưa được mở.
     *
     * <p>Nếu cấu hình trỏ tới máy chủ từ xa (IP/domain khác), phương thức sẽ không bật server nhúng
     * và trả về {@code false}. Nếu cổng local đã mở sẵn (đã chạy {@code server.jar} hoặc cửa sổ User khác
     * đã khởi chạy server nhúng), phương thức trả về {@code true} ngay.
     *
     * @return {@code true} nếu server local đang chạy (sẵn có hoặc vừa tự khởi động thành công);
     *         {@code false} nếu dùng host từ xa hoặc không thể khởi chạy server nhúng.
     */
    public static boolean ensureLocalServerRunning() {
        String host = ConfigManager.getServerHost();
        int port = ConfigManager.getServerPort();
        return ensureLocalServerRunning(host, port);
    }

    /**
     * Phiên bản có tham số của {@link #ensureLocalServerRunning()} (thuận tiện khi cấu hình động hoặc kiểm thử).
     *
     * @param host địa chỉ máy chủ Socket.
     * @param port cổng TCP của máy chủ Socket.
     * @return {@code true} nếu server local sẵn sàng nhận kết nối; ngược lại {@code false}.
     */
    public static boolean ensureLocalServerRunning(String host, int port) {
        if (!isLocalHost(host)) {
            return false;
        }
        if (isPortOpen("127.0.0.1", port, PORT_PROBE_TIMEOUT_MS)) {
            return true;
        }

        synchronized (EMBEDDED_LOCK) {
            if (embeddedServer != null && embeddedServer.isRunning() && embeddedServer.getPort() == port) {
                return true;
            }
            if (isPortOpen("127.0.0.1", port, PORT_PROBE_TIMEOUT_MS)) {
                return true;
            }

            ChatServer server = new ChatServer(port, true);
            try {
                server.startAsync();
                embeddedServer = server;
                registerEmbeddedShutdownHook();
                return true;
            } catch (IOException e) {
                // Có thể một tiến trình khác vừa kịp mở đúng cổng này ngay trước đó
                if (isPortOpen("127.0.0.1", port, PORT_PROBE_TIMEOUT_MS)) {
                    return true;
                }
                System.err.println("[ChatServer] Không thể tự khởi chạy server nhúng tại cổng "
                        + port + ": " + e.getMessage());
                return false;
            }
        }
    }

    /**
     * Dừng server nhúng (nếu tiến trình hiện tại là tiến trình đã khởi tạo nó).
     */
    public static void stopEmbeddedServer() {
        synchronized (EMBEDDED_LOCK) {
            if (embeddedServer != null) {
                embeddedServer.stop();
                embeddedServer = null;
            }
        }
    }

    /**
     * @return thực thể server nhúng đang chạy trong tiến trình này, hoặc {@code null} nếu không có.
     */
    public static ChatServer getEmbeddedServer() {
        return embeddedServer;
    }

    private static void registerEmbeddedShutdownHook() {
        if (!embeddedShutdownHookRegistered) {
            embeddedShutdownHookRegistered = true;
            Runtime.getRuntime().addShutdownHook(new Thread(ChatServer::stopEmbeddedServer, "ChatServer-EmbeddedShutdown"));
        }
    }

    private static boolean isLocalHost(String host) {
        if (host == null || host.isBlank()) {
            return true;
        }
        String normalized = host.trim().toLowerCase();
        return "localhost".equals(normalized)
                || "127.0.0.1".equals(normalized)
                || "::1".equals(normalized)
                || "0.0.0.0".equals(normalized);
    }

    private static boolean isPortOpen(String host, int port, int timeoutMs) {
        try (Socket probe = new Socket()) {
            probe.connect(new InetSocketAddress(host, port), timeoutMs);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    // -------------------------------------------------------------------------
    // Điểm vào độc lập để chạy / đóng gói server.jar
    // -------------------------------------------------------------------------

    /**
     * Điểm vào chính cho {@code server.jar}.
     *
     * <p>Cách chạy:
     * <pre>{@code
     * java -Dfile.encoding=UTF-8 -cp "bin;lib/*" server.ChatServer
     * java -Dfile.encoding=UTF-8 -cp "bin;lib/*" server.ChatServer --port 5555
     * }</pre>
     */
    public static void main(String[] args) {
        int port = resolvePortFromArgs(args);

        System.out.println("=====================================================================");
        System.out.println(" CHATCONNECT — REALTIME TCP SOCKET SERVER");
        System.out.println("=====================================================================");
        try {
            System.out.println("  File cấu hình : " + ConfigManager.getLoadedConfigPath());
            System.out.println("  Server host   : " + ConfigManager.getServerHost());
        } catch (RuntimeException e) {
            System.out.println("  Cảnh báo cấu hình: " + e.getMessage());
        }
        System.out.println("  Cổng lắng nghe: " + port);

        boolean dbOk = DBConnection.testConnection();
        System.out.println("  PostgreSQL DB : " + (dbOk
                ? "KẾT NỐI THÀNH CÔNG"
                : "CHƯA KẾT NỐI ĐƯỢC (chuyển tiếp tin nhắn nhóm qua DB sẽ bị hạn chế)"));
        System.out.println("=====================================================================");

        ChatServer server = new ChatServer(port, false);
        Runtime.getRuntime().addShutdownHook(new Thread(server::stop, "ChatServer-ShutdownHook"));

        try {
            server.start();
        } catch (IOException e) {
            System.err.println("[ChatServer] Không thể khởi động máy chủ trên cổng " + port + ": " + e.getMessage());
            System.exit(1);
        }
    }

    private static int resolvePortFromArgs(String[] args) {
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                if ("--port".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                    try {
                        return Integer.parseInt(args[i + 1].trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (args.length == 1) {
                try {
                    return Integer.parseInt(args[0].trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        try {
            return ConfigManager.getServerPort();
        } catch (RuntimeException e) {
            return 5555;
        }
    }
}
