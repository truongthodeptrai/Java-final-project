package server;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Xử lý vòng đời kết nối TCP của một client duy nhất trên luồng riêng cho {@link ChatServer}.
 *
 * <p>Quy trình hoạt động:
 * <ol>
 *   <li>Chờ gói tin {@link SocketProtocol.EventType#AUTH} chứa {@code userId} hợp lệ.</li>
 *   <li>Đăng ký phiên vào {@link ChatServer} (nhận {@code ONLINE_LIST} và broadcast {@code PRESENCE_UPDATE} ONLINE).</li>
 *   <li>Liên tục đọc từng dòng JSON UTF-8 và chuyển tiếp các sự kiện {@code CHAT_PRIVATE}, {@code CHAT_GROUP},
 *       {@code FRIEND_EVENT}, {@code GROUP_EVENT}, {@code ONLINE_LIST}.</li>
 *   <li>Khi ngắt kết nối (hoặc có lỗi mạng), tự động dọn dẹp tài nguyên và thông báo {@link ChatServer}
 *       broadcast trạng thái {@code OFFLINE}.</li>
 * </ol>
 */
public class ClientHandler implements Runnable {

    /** Thời gian chờ tối đa (ms) để client gửi gói AUTH sau khi mở kết nối TCP. */
    private static final int AUTH_HANDSHAKE_TIMEOUT_MS = 15_000;

    private final Socket socket;
    private final ChatServer server;
    private final Object writeLock = new Object();
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private BufferedReader reader;
    private BufferedWriter writer;

    private volatile Long authenticatedUserId;
    private volatile String username;
    private volatile String fullName;

    /**
     * Khởi tạo bộ xử lý cho một kết nối {@link Socket} mới được chấp nhận.
     *
     * @param socket kết nối TCP từ client.
     * @param server thực thể {@link ChatServer} chủ quản.
     */
    public ClientHandler(Socket socket, ChatServer server) {
        this.socket = socket;
        this.server = server;
    }

    public Long getAuthenticatedUserId() {
        return authenticatedUserId;
    }

    public String getUsername() {
        return username;
    }

    public String getFullName() {
        return fullName;
    }

    public boolean isClosed() {
        return closed.get() || socket.isClosed();
    }

    @Override
    public void run() {
        try {
            socket.setTcpNoDelay(true);
            socket.setKeepAlive(true);
            reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

            if (!performAuthHandshake()) {
                return;
            }

            server.registerClient(this);

            // Vòng lặp đọc gói tin JSON 1 dòng sau khi đã xác thực
            String line;
            while (!closed.get() && (line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                SocketProtocol.Packet packet = SocketProtocol.fromJson(line);
                if (packet == null) {
                    continue;
                }
                handlePacket(packet);
            }
        } catch (SocketTimeoutException ignored) {
            // Hết thời gian chờ gói AUTH -> đóng kết nối gọn gàng
        } catch (SocketException ignored) {
            // Client ngắt kết nối đột ngột hoặc server chủ động đóng socket
        } catch (IOException e) {
            if (!closed.get() && server.isRunning()) {
                System.err.println("[ChatServer] Lỗi I/O từ client userId=" + authenticatedUserId + ": " + e.getMessage());
            }
        } finally {
            cleanup();
        }
    }

    /**
     * Đọc và kiểm tra gói tin {@code AUTH} đầu tiên.
     *
     * @return {@code true} nếu xác thực thành công với {@code userId > 0}; ngược lại {@code false}.
     */
    private boolean performAuthHandshake() throws IOException {
        socket.setSoTimeout(AUTH_HANDSHAKE_TIMEOUT_MS);

        String firstLine;
        while ((firstLine = reader.readLine()) != null) {
            if (!firstLine.isBlank()) {
                break;
            }
        }

        // Kết nối bị đóng ngay (ví dụ lệnh dò cổng của ensureLocalServerRunning()) -> thoát êm
        if (firstLine == null) {
            return false;
        }

        SocketProtocol.Packet authPacket = SocketProtocol.fromJson(firstLine);
        if (authPacket == null
                || authPacket.getType() != SocketProtocol.EventType.AUTH
                || authPacket.getUserId() == null
                || authPacket.getUserId() <= 0) {
            sendPacket(SocketProtocol.forceLogout(null, "Xác thực kết nối Socket thất bại (thiếu userId hợp lệ)."));
            return false;
        }

        this.authenticatedUserId = authPacket.getUserId();
        this.username = authPacket.getUsername();
        this.fullName = authPacket.getFullName();

        // Hủy timeout sau khi xác thực xong để kết nối realtime duy trì ổn định khi nhàn rỗi
        socket.setSoTimeout(0);
        return true;
    }

    /**
     * Điều phối gói tin từ client đã xác thực tới {@link ChatServer}.
     */
    private void handlePacket(SocketProtocol.Packet packet) {
        Long uid = this.authenticatedUserId;
        if (uid == null) {
            return;
        }

        switch (packet.getType()) {
            case CHAT_PRIVATE:
                packet.setSenderId(uid);
                if (packet.getSenderName() == null || packet.getSenderName().isBlank()) {
                    packet.setSenderName(resolveDisplayName());
                }
                server.routePrivateMessage(packet);
                break;

            case CHAT_GROUP:
                packet.setSenderId(uid);
                if (packet.getSenderName() == null || packet.getSenderName().isBlank()) {
                    packet.setSenderName(resolveDisplayName());
                }
                server.routeGroupMessage(packet);
                break;

            case FRIEND_EVENT:
                packet.setSenderId(uid);
                packet.setUserId(uid);
                if (packet.getUsername() == null || packet.getUsername().isBlank()) {
                    packet.setUsername(this.username);
                }
                if (packet.getFullName() == null || packet.getFullName().isBlank()) {
                    packet.setFullName(this.fullName);
                }
                server.routeFriendEvent(packet);
                break;

            case GROUP_EVENT:
                packet.setSenderId(uid);
                if (packet.getSenderName() == null || packet.getSenderName().isBlank()) {
                    packet.setSenderName(resolveDisplayName());
                }
                server.routeGroupEvent(packet);
                break;

            case ONLINE_LIST:
            case AUTH:
                // Cho phép client yêu cầu làm mới danh sách user đang online
                sendPacket(SocketProtocol.onlineList(server.getOnlineUserIds()));
                break;

            case PRESENCE_UPDATE:
            case FORCE_LOGOUT:
            default:
                // Trạng thái hiện diện và lệnh buộc đăng xuất do phía Server quản lý
                break;
        }
    }

    /**
     * Gửi một {@link SocketProtocol.Packet} xuống client (an toàn đa luồng).
     *
     * @param packet gói tin cần gửi.
     * @return {@code true} nếu ghi thành công vào luồng ra; {@code false} nếu kết nối đã đóng hoặc gặp lỗi.
     */
    public boolean sendPacket(SocketProtocol.Packet packet) {
        if (packet == null) {
            return false;
        }
        return sendRawJson(SocketProtocol.toJson(packet));
    }

    /**
     * Gửi một dòng JSON đã tuần tự hóa xuống client (đồng bộ hóa theo {@code writeLock} để không xen lẫn dòng).
     *
     * @param jsonLine chuỗi JSON 1 dòng.
     * @return {@code true} nếu gửi thành công; ngược lại {@code false}.
     */
    public boolean sendRawJson(String jsonLine) {
        if (jsonLine == null || closed.get()) {
            return false;
        }
        synchronized (writeLock) {
            if (closed.get() || writer == null || socket.isClosed()) {
                return false;
            }
            try {
                writer.write(jsonLine);
                writer.write('\n');
                writer.flush();
                return true;
            } catch (IOException e) {
                closeSocketQuietly();
                return false;
            }
        }
    }

    /**
     * Gửi gói tin {@code FORCE_LOGOUT} và ngắt kết nối client này ngay lập tức.
     *
     * @param reason lý do hiển thị cho người dùng phía client.
     */
    public void forceDisconnect(String reason) {
        if (!closed.get()) {
            sendPacket(SocketProtocol.forceLogout(authenticatedUserId, reason));
        }
        close();
    }

    /**
     * Đóng kết nối TCP của client này (an toàn gọi từ nhiều luồng).
     */
    public void close() {
        if (closed.compareAndSet(false, true)) {
            closeSocketQuietly();
        }
    }

    private void cleanup() {
        closed.set(true);
        closeSocketQuietly();
        if (authenticatedUserId != null) {
            server.unregisterClient(this);
        }
    }

    private void closeSocketQuietly() {
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignored) {
            // Bỏ qua lỗi khi đóng socket
        }
    }

    private String resolveDisplayName() {
        if (fullName != null && !fullName.isBlank()) {
            return fullName;
        }
        if (username != null && !username.isBlank()) {
            return username;
        }
        return "User #" + authenticatedUserId;
    }
}
