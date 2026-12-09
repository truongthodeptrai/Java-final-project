package server;

import common.DBConnection;
import user.service.ChatClient;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.net.ServerSocket;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Chương trình kiểm thử tích hợp cho tầng giao tiếp thời gian thực TCP Socket + JSON (Gson):
 * {@link SocketProtocol}, {@link ClientHandler}, {@link ChatServer}, và {@link ChatClient}.
 *
 * <p>Cách chạy từ thư mục gốc {@code Java-final-project}:
 * <pre>{@code
 * javac -encoding UTF-8 -d bin -cp "lib/*" src/common/*.java src/server/*.java src/user/service/*.java
 * java -Dfile.encoding=UTF-8 -cp "bin;lib/*" server.SocketSelfTest
 * }</pre>
 */
public class SocketSelfTest {

    public static void main(String[] args) {
        System.out.println("=====================================================================");
        System.out.println(" CHATCONNECT — REALTIME TCP SOCKET SELF-TEST");
        System.out.println("=====================================================================");

        boolean allPassed = true;
        allPassed &= testProtocolSerialization();
        allPassed &= testRealtimeClientServerFlow();

        System.out.println("\n=====================================================================");
        if (allPassed) {
            System.out.println(" KẾT QUẢ TỔNG THỂ: OK — Tầng TCP Socket + ChatClient hoạt động chuẩn!");
        } else {
            System.out.println(" KẾT QUẢ TỔNG THỂ: CÓ LỖI — Vui lòng xem chi tiết các mục [FAIL] ở trên.");
        }
        System.out.println("=====================================================================");

        // Đảm bảo dọn dẹp server nhúng nếu test đã bật
        ChatServer.stopEmbeddedServer();
        System.exit(allPassed ? 0 : 1);
    }

    private static boolean testProtocolSerialization() {
        System.out.println("\n[1/2] Kiểm thử SocketProtocol (JSON 1 dòng, UTF-8 tiếng Việt, đủ 8 EventType)...");
        try {
            List<SocketProtocol.Packet> samples = Arrays.asList(
                    SocketProtocol.auth(10L, "an_nguyen", "Nguyễn Văn An"),
                    SocketProtocol.presenceUpdate(10L, "an_nguyen", "Nguyễn Văn An", true),
                    SocketProtocol.onlineList(Arrays.asList(10L, 20L, 30L)),
                    SocketProtocol.chatPrivate(101L, 10L, "Nguyễn Văn An", 20L, "Xin chào!\nDòng 2 tiếng Việt có dấu", "2026-12-09 12:00:00"),
                    SocketProtocol.chatGroup(102L, 10L, "Nguyễn Văn An", 1L, "Nhóm Đồ án Java", "base64Cipher==", true, "base64Iv==", 2, "2026-12-09 12:01:00"),
                    SocketProtocol.friendEvent(10L, "an_nguyen", "Nguyễn Văn An", 20L, SocketProtocol.FriendAction.REQUEST_ACCEPTED),
                    SocketProtocol.groupEvent(10L, 1L, "Nhóm mới", SocketProtocol.GroupAction.GROUP_RENAMED, Arrays.asList(20L, 30L), "Đổi tên nhóm"),
                    SocketProtocol.forceLogout(20L, "Tài khoản bị khóa bởi quản trị viên.")
            );

            for (SocketProtocol.Packet p : samples) {
                String json = SocketProtocol.toJson(p);
                assertTrue(!json.contains("\n") && !json.contains("\r"),
                        "JSON phải nằm trên đúng 1 dòng: " + p.getType());
                SocketProtocol.Packet decoded = SocketProtocol.fromJson(json);
                assertTrue(decoded != null && decoded.getType() == p.getType(),
                        "Decode thất bại cho gói tin loại: " + p.getType());
            }

            // Kiểm tra xuống dòng trong nội dung tin nhắn được Gson escape an toàn và giữ nguyên khi decode
            SocketProtocol.Packet multiline = SocketProtocol.fromJson(SocketProtocol.toJson(samples.get(3)));
            assertTrue("Xin chào!\nDòng 2 tiếng Việt có dấu".equals(multiline.getContent()),
                    "Nội dung tin nhắn nhiều dòng tiếng Việt phải bảo toàn sau encode/decode.");

            assertTrue(SocketProtocol.fromJson("not-json") == null, "JSON hỏng phải trả về null an toàn.");
            assertTrue(SocketProtocol.fromJson("") == null, "Dòng trống phải trả về null an toàn.");

            System.out.println("  => [OK] SocketProtocol vượt qua kiểm thử 8/8 loại sự kiện.");
            return true;
        } catch (Throwable t) {
            System.out.println("  => [FAIL] SocketProtocol lỗi: " + t.getMessage());
            t.printStackTrace(System.out);
            return false;
        }
    }

    private static boolean testRealtimeClientServerFlow() {
        System.out.println("\n[2/2] Kiểm thử ChatServer + ClientHandler + ChatClient trên localhost...");
        ChatClient client1 = new ChatClient();
        ChatClient client2 = new ChatClient();
        ChatClient client2Duplicate = new ChatClient();

        try {
            // Tìm 1 cổng trống tạm thời để không đụng server.port đang chạy khác (nếu có)
            int testPort = findFreePort();

            // Kiểm tra ensureLocalServerRunning() với host từ xa phải trả về false
            assertTrue(!ChatServer.ensureLocalServerRunning("192.0.2.10", testPort),
                    "Host từ xa không được phép tự bật server nhúng.");

            // Kiểm tra ensureLocalServerRunning() trên localhost phải tự bật server nhúng
            boolean started = ChatServer.ensureLocalServerRunning("localhost", testPort);
            assertTrue(started, "ensureLocalServerRunning() phải tự khởi chạy server nhúng trên localhost.");
            assertTrue(ChatServer.ensureLocalServerRunning("localhost", testPort),
                    "Gọi lại ensureLocalServerRunning() khi cổng đã mở phải trả về true.");
            System.out.println("  - ensureLocalServerRunning(localhost, " + testPort + ") : OK");

            // Chuẩn bị ID test: ưu tiên lấy 2 thành viên cùng 1 nhóm thật từ DB nếu kết nối được
            long user1Id = 1001L;
            long user2Id = 1002L;
            Long realGroupId = null;
            List<Long> dbGroupPair = tryFindGroupMemberPairFromDb();
            if (dbGroupPair != null && dbGroupPair.size() == 3) {
                realGroupId = dbGroupPair.get(0);
                user1Id = dbGroupPair.get(1);
                user2Id = dbGroupPair.get(2);
                System.out.println("  - Phát hiện nhóm thật từ PostgreSQL: groupId=" + realGroupId
                        + " (user1=" + user1Id + ", user2=" + user2Id + ")");
            } else {
                System.out.println("  - PostgreSQL chưa kết nối hoặc chưa có nhóm mẫu; kiểm thử CHAT_GROUP bằng fallback targetUserIds.");
            }

            final long u1 = user1Id;
            final long u2 = user2Id;

            // --- Bước A: Kết nối Client 1 & Client 2, xác nhận ONLINE_LIST + PRESENCE_UPDATE trên EDT ---
            CountDownLatch c1SeesC2Online = new CountDownLatch(1);
            CountDownLatch c2SeesC1InOnlineList = new CountDownLatch(1);
            AtomicBoolean c1CallbackOnEdt = new AtomicBoolean(false);
            AtomicBoolean c2CallbackOnEdt = new AtomicBoolean(false);

            CountDownLatch c2ReceivesPrivate = new CountDownLatch(1);
            AtomicReference<SocketProtocol.Packet> receivedPrivateRef = new AtomicReference<>();

            CountDownLatch c2ReceivesGroup = new CountDownLatch(1);
            AtomicReference<SocketProtocol.Packet> receivedGroupRef = new AtomicReference<>();

            CountDownLatch c2ReceivesFriendEvent = new CountDownLatch(1);
            AtomicReference<SocketProtocol.Packet> receivedFriendRef = new AtomicReference<>();

            CountDownLatch c2ReceivesGroupEvent = new CountDownLatch(1);
            AtomicReference<SocketProtocol.Packet> receivedGroupEventRef = new AtomicReference<>();

            CountDownLatch c2ForcedLogout = new CountDownLatch(1);
            AtomicReference<String> forceLogoutReasonRef = new AtomicReference<>();

            CountDownLatch c2DupSeesC1Offline = new CountDownLatch(1);
            AtomicBoolean c1UnexpectedC2Offline = new AtomicBoolean(false);

            client1.addListener(new ChatClient.ChatEventListener() {
                @Override
                public void onPresenceUpdate(long userId, String username, String fullName, boolean online) {
                    if (userId == u2 && online) {
                        c1CallbackOnEdt.set(SwingUtilities.isEventDispatchThread());
                        c1SeesC2Online.countDown();
                    } else if (userId == u2 && !online) {
                        c1UnexpectedC2Offline.set(true);
                    }
                }
            });

            client2.addListener(new ChatClient.ChatEventListener() {
                @Override
                public void onOnlineList(Set<Long> onlineUserIds) {
                    if (onlineUserIds.contains(u1) && onlineUserIds.contains(u2)) {
                        c2CallbackOnEdt.set(SwingUtilities.isEventDispatchThread());
                        c2SeesC1InOnlineList.countDown();
                    }
                }

                @Override
                public void onPrivateMessage(SocketProtocol.Packet packet) {
                    assertTrue(SwingUtilities.isEventDispatchThread(), "onPrivateMessage phải chạy trên EDT.");
                    receivedPrivateRef.set(packet);
                    c2ReceivesPrivate.countDown();
                }

                @Override
                public void onGroupMessage(SocketProtocol.Packet packet) {
                    assertTrue(SwingUtilities.isEventDispatchThread(), "onGroupMessage phải chạy trên EDT.");
                    receivedGroupRef.set(packet);
                    c2ReceivesGroup.countDown();
                }

                @Override
                public void onFriendEvent(SocketProtocol.Packet packet) {
                    receivedFriendRef.set(packet);
                    c2ReceivesFriendEvent.countDown();
                }

                @Override
                public void onGroupEvent(SocketProtocol.Packet packet) {
                    receivedGroupEventRef.set(packet);
                    c2ReceivesGroupEvent.countDown();
                }

                @Override
                public void onForceLogout(String reason) {
                    assertTrue(SwingUtilities.isEventDispatchThread(), "onForceLogout phải chạy trên EDT.");
                    forceLogoutReasonRef.set(reason);
                    c2ForcedLogout.countDown();
                }
            });

            client1.connect("localhost", testPort, u1, "an_nguyen", "Nguyễn Văn An");
            client2.connect("localhost", testPort, u2, "binh_tran", "Trần Thị Bình");

            assertTrue(c1SeesC2Online.await(5, TimeUnit.SECONDS), "Client 1 phải nhận PRESENCE_UPDATE online của Client 2.");
            assertTrue(c2SeesC1InOnlineList.await(5, TimeUnit.SECONDS), "Client 2 phải nhận ONLINE_LIST chứa Client 1 và Client 2.");
            assertTrue(c1CallbackOnEdt.get(), "Callback của Client 1 phải chạy trên SwingUtilities.invokeLater (EDT).");
            assertTrue(c2CallbackOnEdt.get(), "Callback của Client 2 phải chạy trên SwingUtilities.invokeLater (EDT).");
            assertTrue(client1.isUserOnline(u2) && client2.isUserOnline(u1), "Cache trạng thái online của 2 client phải khớp nhau.");
            System.out.println("  - ONLINE_LIST & PRESENCE_UPDATE (ONLINE) trên EDT : OK");

            // --- Bước B: Client 1 gửi CHAT_PRIVATE -> Client 2 nhận tức thì ---
            String privateText = "Chào Bình! Tin nhắn realtime tiếng Việt có dấu 🚀";
            assertTrue(client1.sendPrivateMessage(501L, u2, privateText, "2026-12-09 12:10:00"),
                    "Gửi CHAT_PRIVATE phải thành công.");
            assertTrue(c2ReceivesPrivate.await(5, TimeUnit.SECONDS), "Client 2 phải nhận CHAT_PRIVATE tức thì.");
            assertTrue(privateText.equals(receivedPrivateRef.get().getContent()), "Nội dung CHAT_PRIVATE phải khớp.");
            assertTrue(Long.valueOf(u1).equals(receivedPrivateRef.get().getSenderId()), "senderId CHAT_PRIVATE phải khớp Client 1.");
            System.out.println("  - CHAT_PRIVATE (Client 1 -> Client 2)             : OK");

            // --- Bước C: Client 1 gửi CHAT_GROUP -> Client 2 nhận tức thì ---
            if (realGroupId != null) {
                // Gửi KHÔNG cần targetUserIds để kiểm chứng Server tự lấy thành viên từ DBConnection!
                assertTrue(client1.sendGroupMessage(502L, realGroupId, "Nhóm Đồ án Java",
                                "Tin nhắn nhóm truy vấn thành viên từ DB", false, null, null, "2026-12-09 12:11:00"),
                        "Gửi CHAT_GROUP phải thành công.");
            } else {
                SocketProtocol.Packet groupPacket = SocketProtocol.chatGroup(
                        502L, u1, "Nguyễn Văn An", 999L, "Nhóm Test",
                        "Tin nhắn nhóm fallback", true, "ivBase64==", 1, "2026-12-09 12:11:00");
                groupPacket.setTargetUserIds(Arrays.asList(u1, u2));
                assertTrue(client1.sendPacket(groupPacket), "Gửi CHAT_GROUP fallback phải thành công.");
            }
            assertTrue(c2ReceivesGroup.await(5, TimeUnit.SECONDS), "Client 2 phải nhận CHAT_GROUP tức thì.");
            assertTrue(Long.valueOf(u1).equals(receivedGroupRef.get().getSenderId()), "senderId CHAT_GROUP phải khớp.");
            System.out.println("  - CHAT_GROUP (Client 1 -> Client 2"
                    + (realGroupId != null ? " qua DBConnection" : " qua fallback") + ") : OK");

            // --- Bước D: FRIEND_EVENT & GROUP_EVENT ---
            assertTrue(client1.sendFriendEvent(u2, SocketProtocol.FriendAction.REQUEST_ACCEPTED),
                    "Gửi FRIEND_EVENT phải thành công.");
            assertTrue(c2ReceivesFriendEvent.await(5, TimeUnit.SECONDS), "Client 2 phải nhận FRIEND_EVENT.");
            assertTrue(SocketProtocol.FriendAction.REQUEST_ACCEPTED.equals(receivedFriendRef.get().getAction()),
                    "Action FRIEND_EVENT phải khớp.");

            assertTrue(client1.sendGroupEvent(realGroupId != null ? realGroupId : 999L,
                            "Nhóm Đổi Tên", SocketProtocol.GroupAction.GROUP_RENAMED, Arrays.asList(u2), "Đã đổi tên nhóm"),
                    "Gửi GROUP_EVENT phải thành công.");
            assertTrue(c2ReceivesGroupEvent.await(5, TimeUnit.SECONDS), "Client 2 phải nhận GROUP_EVENT.");
            assertTrue(SocketProtocol.GroupAction.GROUP_RENAMED.equals(receivedGroupEventRef.get().getAction()),
                    "Action GROUP_EVENT phải khớp.");
            System.out.println("  - FRIEND_EVENT & GROUP_EVENT                      : OK");

            // --- Bước E: Đăng nhập trùng userId -> phiên cũ nhận FORCE_LOGOUT ---
            client2Duplicate.addListener(new ChatClient.ChatEventListener() {
                @Override
                public void onPresenceUpdate(long userId, String username, String fullName, boolean online) {
                    if (userId == u1 && !online) {
                        c2DupSeesC1Offline.countDown();
                    }
                }
            });
            client2Duplicate.connect("localhost", testPort, u2, "binh_tran", "Trần Thị Bình");
            assertTrue(c2ForcedLogout.await(5, TimeUnit.SECONDS), "Phiên cũ của user 2 phải nhận FORCE_LOGOUT.");
            assertTrue(forceLogoutReasonRef.get() != null && !forceLogoutReasonRef.get().isBlank(),
                    "Lý do FORCE_LOGOUT không được rỗng.");
            Thread.sleep(200);
            assertTrue(!c1UnexpectedC2Offline.get(),
                    "Phiên cũ bị FORCE_LOGOUT không được broadcast OFFLINE giả cho Client 1.");
            System.out.println("  - FORCE_LOGOUT (đăng nhập trùng userId)           : OK");

            // --- Bước F: Client 1 ngắt kết nối -> Client 2 mới nhận PRESENCE_UPDATE OFFLINE ---
            client1.disconnect();
            assertTrue(c2DupSeesC1Offline.await(5, TimeUnit.SECONDS),
                    "Client 2 phải nhận PRESENCE_UPDATE OFFLINE khi Client 1 ngắt kết nối.");
            assertTrue(!client2Duplicate.isUserOnline(u1), "Client 2 phải cập nhật user1 = offline.");
            System.out.println("  - PRESENCE_UPDATE (OFFLINE khi ngắt kết nối)      : OK");

            System.out.println("  => [OK] Toàn bộ kịch bản ChatServer / ClientHandler / ChatClient ĐẠT.");
            return true;
        } catch (Throwable t) {
            System.out.println("  => [FAIL] Kiểm thử Socket lỗi: " + t.getMessage());
            t.printStackTrace(System.out);
            return false;
        } finally {
            client1.disconnect();
            client2.disconnect();
            client2Duplicate.disconnect();
            ChatServer.stopEmbeddedServer();
        }
    }

    /**
     * Tìm 1 nhóm thật có ít nhất 2 thành viên trong PostgreSQL để kiểm chứng trực tiếp
     * tính năng lấy thành viên nhóm từ {@link DBConnection} trong {@link ChatServer}.
     *
     * @return danh sách 3 phần tử {@code [groupId, userId1, userId2]} hoặc {@code null} nếu DB không khả dụng.
     */
    private static List<Long> tryFindGroupMemberPairFromDb() {
        String sql = "SELECT group_id, user_id FROM group_members "
                + "WHERE group_id = (SELECT group_id FROM group_members GROUP BY group_id HAVING COUNT(*) >= 2 LIMIT 1) "
                + "ORDER BY user_id ASC LIMIT 2";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            Long groupId = null;
            List<Long> members = new ArrayList<>();
            while (rs.next()) {
                groupId = rs.getLong("group_id");
                members.add(rs.getLong("user_id"));
            }
            if (groupId != null && members.size() >= 2) {
                return Arrays.asList(groupId, members.get(0), members.get(1));
            }
        } catch (Exception ignored) {
            // DB chưa chạy hoặc sandbox chặn mạng tới PostgreSQL -> sẽ dùng fallback
        }
        return null;
    }

    private static int findFreePort() throws IOException {
        try (ServerSocket ss = new ServerSocket(0)) {
            return ss.getLocalPort();
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
