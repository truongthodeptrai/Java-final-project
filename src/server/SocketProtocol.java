package server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Định nghĩa giao thức gói tin JSON 1 dòng (line-delimited JSON / NDJSON)
 * dùng cho giao tiếp thời gian thực qua TCP Socket giữa {@link ChatServer} và {@code user.service.ChatClient}.
 *
 * <p>Mỗi gói tin được tuần tự hóa thành đúng 1 dòng JSON mã hóa UTF-8, kết thúc bằng {@code \n}.
 * Hỗ trợ đầy đủ 8 loại sự kiện chuẩn của ChatConnect:
 * <ul>
 *   <li>{@link EventType#AUTH} — Xác thực phiên kết nối theo {@code userId}.</li>
 *   <li>{@link EventType#PRESENCE_UPDATE} — Cập nhật trạng thái online/offline theo thời gian thực (U6a, U8).</li>
 *   <li>{@link EventType#ONLINE_LIST} — Danh sách các {@code userId} đang online khi mới đăng nhập hoặc làm mới.</li>
 *   <li>{@link EventType#CHAT_PRIVATE} — Tin nhắn 1-1 thời gian thực (U11a).</li>
 *   <li>{@link EventType#CHAT_GROUP} — Tin nhắn nhóm thời gian thực, hỗ trợ cả nhóm E2EE (U12f, U12g).</li>
 *   <li>{@link EventType#FRIEND_EVENT} — Sự kiện kết bạn / đồng ý / từ chối / hủy kết bạn / block (U6–U7).</li>
 *   <li>{@link EventType#GROUP_EVENT} — Sự kiện tạo nhóm / đổi tên / thêm-xóa thành viên / phân quyền / xoay khóa E2EE (U12).</li>
 *   <li>{@link EventType#FORCE_LOGOUT} — Buộc đăng xuất khi đăng nhập nơi khác hoặc tài khoản bị khóa.</li>
 * </ul>
 */
public final class SocketProtocol {

    /** Bộ tuần tự hóa Gson gọn 1 dòng, giữ nguyên ký tự tiếng Việt và không escape ký tự HTML. */
    private static final Gson GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .create();

    private SocketProtocol() {
        // Utility class
    }

    /**
     * Các loại sự kiện chuẩn trong giao thức TCP Socket ChatConnect.
     */
    public enum EventType {
        AUTH,
        PRESENCE_UPDATE,
        ONLINE_LIST,
        CHAT_PRIVATE,
        CHAT_GROUP,
        FRIEND_EVENT,
        GROUP_EVENT,
        FORCE_LOGOUT
    }

    /**
     * Hằng số các hành động phụ (action) thường dùng cho {@link EventType#FRIEND_EVENT}.
     */
    public static final class FriendAction {
        public static final String REQUEST_SENT = "REQUEST_SENT";
        public static final String REQUEST_ACCEPTED = "REQUEST_ACCEPTED";
        public static final String REQUEST_REJECTED = "REQUEST_REJECTED";
        public static final String UNFRIENDED = "UNFRIENDED";
        public static final String BLOCKED = "BLOCKED";

        private FriendAction() {}
    }

    /**
     * Hằng số các hành động phụ (action) thường dùng cho {@link EventType#GROUP_EVENT}.
     */
    public static final class GroupAction {
        public static final String GROUP_CREATED = "GROUP_CREATED";
        public static final String GROUP_RENAMED = "GROUP_RENAMED";
        public static final String MEMBER_ADDED = "MEMBER_ADDED";
        public static final String MEMBER_REMOVED = "MEMBER_REMOVED";
        public static final String ROLE_UPDATED = "ROLE_UPDATED";
        public static final String E2EE_ENABLED = "E2EE_ENABLED";
        public static final String KEY_ROTATED = "KEY_ROTATED";

        private GroupAction() {}
    }

    /**
     * Đối tượng gói tin JSON trao đổi giữa Client và Server.
     * Các trường không dùng đến sẽ để {@code null} để Gson tự động bỏ qua khi serialize.
     */
    public static class Packet {
        private EventType type;

        // Thông tin xác thực / hiện diện
        private Long userId;
        private String username;
        private String fullName;
        private Boolean online;
        private List<Long> onlineUserIds;

        // Thông tin tin nhắn 1-1 & nhóm
        private Long messageId;
        private Long senderId;
        private String senderName;
        private Long recipientId;
        private Long groupId;
        private String groupName;
        private String content;
        private Boolean encrypted;
        private String iv;
        private Integer keyVersion;
        private String timestamp;

        // Thông tin sự kiện bạn bè / nhóm / force logout
        private String action;
        private List<Long> targetUserIds;
        private String reason;
        private Map<String, String> metadata;

        public Packet() {
        }

        public Packet(EventType type) {
            this.type = type;
        }

        public EventType getType() {
            return type;
        }

        public void setType(EventType type) {
            this.type = type;
        }

        public Long getUserId() {
            return userId;
        }

        public void setUserId(Long userId) {
            this.userId = userId;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getFullName() {
            return fullName;
        }

        public void setFullName(String fullName) {
            this.fullName = fullName;
        }

        public Boolean getOnline() {
            return online;
        }

        public boolean isOnline() {
            return Boolean.TRUE.equals(online);
        }

        public void setOnline(Boolean online) {
            this.online = online;
        }

        public List<Long> getOnlineUserIds() {
            return onlineUserIds;
        }

        public void setOnlineUserIds(List<Long> onlineUserIds) {
            this.onlineUserIds = onlineUserIds;
        }

        public Long getMessageId() {
            return messageId;
        }

        public void setMessageId(Long messageId) {
            this.messageId = messageId;
        }

        public Long getSenderId() {
            return senderId;
        }

        public void setSenderId(Long senderId) {
            this.senderId = senderId;
        }

        public String getSenderName() {
            return senderName;
        }

        public void setSenderName(String senderName) {
            this.senderName = senderName;
        }

        public Long getRecipientId() {
            return recipientId;
        }

        public void setRecipientId(Long recipientId) {
            this.recipientId = recipientId;
        }

        public Long getGroupId() {
            return groupId;
        }

        public void setGroupId(Long groupId) {
            this.groupId = groupId;
        }

        public String getGroupName() {
            return groupName;
        }

        public void setGroupName(String groupName) {
            this.groupName = groupName;
        }

        public String getContent() {
            return content;
        }

        public void setContent(String content) {
            this.content = content;
        }

        public Boolean getEncrypted() {
            return encrypted;
        }

        public boolean isEncrypted() {
            return Boolean.TRUE.equals(encrypted);
        }

        public void setEncrypted(Boolean encrypted) {
            this.encrypted = encrypted;
        }

        public String getIv() {
            return iv;
        }

        public void setIv(String iv) {
            this.iv = iv;
        }

        public Integer getKeyVersion() {
            return keyVersion;
        }

        public void setKeyVersion(Integer keyVersion) {
            this.keyVersion = keyVersion;
        }

        public String getTimestamp() {
            return timestamp;
        }

        public void setTimestamp(String timestamp) {
            this.timestamp = timestamp;
        }

        public String getAction() {
            return action;
        }

        public void setAction(String action) {
            this.action = action;
        }

        public List<Long> getTargetUserIds() {
            return targetUserIds;
        }

        public void setTargetUserIds(List<Long> targetUserIds) {
            this.targetUserIds = targetUserIds;
        }

        public String getReason() {
            return reason;
        }

        public void setReason(String reason) {
            this.reason = reason;
        }

        public Map<String, String> getMetadata() {
            return metadata;
        }

        public void setMetadata(Map<String, String> metadata) {
            this.metadata = metadata;
        }

        public void putMetadata(String key, String value) {
            if (key == null) {
                return;
            }
            if (this.metadata == null) {
                this.metadata = new LinkedHashMap<>();
            }
            this.metadata.put(key, value);
        }

        @Override
        public String toString() {
            return toJson(this);
        }
    }

    // -------------------------------------------------------------------------
    // Chuyển đổi JSON 1 dòng
    // -------------------------------------------------------------------------

    /**
     * Chuyển một {@link Packet} thành chuỗi JSON 1 dòng (không chứa ký tự xuống dòng thô).
     *
     * @param packet gói tin cần chuyển đổi.
     * @return chuỗi JSON 1 dòng hợp lệ.
     */
    public static String toJson(Packet packet) {
        if (packet == null) {
            throw new IllegalArgumentException("Packet không được null.");
        }
        String json = GSON.toJson(packet);
        // Đảm bảo tuyệt đối không có ký tự xuống dòng thô phá vỡ khung giao thức 1 dòng
        return json.replace("\r", "").replace("\n", "");
    }

    /**
     * Phân tích một dòng JSON thành đối tượng {@link Packet}.
     *
     * @param jsonLine chuỗi JSON 1 dòng đọc từ Socket.
     * @return đối tượng {@link Packet} nếu hợp lệ và có {@code type}; ngược lại trả về {@code null}.
     */
    public static Packet fromJson(String jsonLine) {
        if (jsonLine == null || jsonLine.isBlank()) {
            return null;
        }
        try {
            Packet packet = GSON.fromJson(jsonLine.trim(), Packet.class);
            if (packet == null || packet.getType() == null) {
                return null;
            }
            return packet;
        } catch (JsonSyntaxException e) {
            return null;
        }
    }

    // -------------------------------------------------------------------------
    // Các hàm khởi tạo nhanh (Factory Methods) cho 8 loại sự kiện
    // -------------------------------------------------------------------------

    /**
     * Tạo gói tin {@code AUTH} gửi ngay sau khi kết nối Socket để định danh phiên người dùng.
     */
    public static Packet auth(long userId, String username, String fullName) {
        Packet p = new Packet(EventType.AUTH);
        p.setUserId(userId);
        p.setUsername(username);
        p.setFullName(fullName);
        return p;
    }

    /**
     * Tạo gói tin {@code PRESENCE_UPDATE} thông báo trạng thái online/offline của một người dùng.
     */
    public static Packet presenceUpdate(long userId, String username, String fullName, boolean online) {
        Packet p = new Packet(EventType.PRESENCE_UPDATE);
        p.setUserId(userId);
        p.setUsername(username);
        p.setFullName(fullName);
        p.setOnline(online);
        return p;
    }

    /**
     * Tạo gói tin {@code ONLINE_LIST} chứa danh sách các {@code userId} đang trực tuyến.
     */
    public static Packet onlineList(List<Long> onlineUserIds) {
        Packet p = new Packet(EventType.ONLINE_LIST);
        p.setOnlineUserIds(onlineUserIds != null ? new ArrayList<>(onlineUserIds) : new ArrayList<>());
        return p;
    }

    /**
     * Tạo gói tin {@code CHAT_PRIVATE} cho tin nhắn 1-1 thời gian thực.
     */
    public static Packet chatPrivate(Long messageId, long senderId, String senderName,
                                     long recipientId, String content, String timestamp) {
        Packet p = new Packet(EventType.CHAT_PRIVATE);
        p.setMessageId(messageId);
        p.setSenderId(senderId);
        p.setSenderName(senderName);
        p.setRecipientId(recipientId);
        p.setContent(content);
        p.setTimestamp(timestamp);
        return p;
    }

    /**
     * Tạo gói tin {@code CHAT_GROUP} cho tin nhắn nhóm (hỗ trợ cả văn bản thường lẫn E2EE AES-GCM).
     */
    public static Packet chatGroup(Long messageId, long senderId, String senderName,
                                   long groupId, String groupName, String content,
                                   boolean encrypted, String iv, Integer keyVersion, String timestamp) {
        Packet p = new Packet(EventType.CHAT_GROUP);
        p.setMessageId(messageId);
        p.setSenderId(senderId);
        p.setSenderName(senderName);
        p.setGroupId(groupId);
        p.setGroupName(groupName);
        p.setContent(content);
        p.setEncrypted(encrypted);
        p.setIv(iv);
        p.setKeyVersion(keyVersion);
        p.setTimestamp(timestamp);
        return p;
    }

    /**
     * Tạo gói tin {@code FRIEND_EVENT} thông báo sự kiện kết bạn / đồng ý / từ chối / hủy / block.
     */
    public static Packet friendEvent(long senderId, String username, String fullName,
                                     long recipientId, String action) {
        Packet p = new Packet(EventType.FRIEND_EVENT);
        p.setSenderId(senderId);
        p.setUserId(senderId);
        p.setUsername(username);
        p.setFullName(fullName);
        p.setRecipientId(recipientId);
        p.setAction(action);
        return p;
    }

    /**
     * Tạo gói tin {@code GROUP_EVENT} thông báo thay đổi nhóm (tạo, đổi tên, thêm/xóa thành viên, phân quyền, E2EE).
     */
    public static Packet groupEvent(long senderId, long groupId, String groupName,
                                    String action, List<Long> targetUserIds, String content) {
        Packet p = new Packet(EventType.GROUP_EVENT);
        p.setSenderId(senderId);
        p.setGroupId(groupId);
        p.setGroupName(groupName);
        p.setAction(action);
        if (targetUserIds != null && !targetUserIds.isEmpty()) {
            p.setTargetUserIds(new ArrayList<>(targetUserIds));
        }
        p.setContent(content);
        return p;
    }

    /**
     * Tạo gói tin {@code FORCE_LOGOUT} yêu cầu client đóng phiên ngay lập tức.
     */
    public static Packet forceLogout(Long userId, String reason) {
        Packet p = new Packet(EventType.FORCE_LOGOUT);
        p.setUserId(userId);
        p.setReason(reason);
        return p;
    }
}
