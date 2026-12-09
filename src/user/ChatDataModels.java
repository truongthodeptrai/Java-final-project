package user;

import java.awt.Color;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * Tập hợp các lớp đối tượng dữ liệu (Data Models) cho phân hệ Người dùng
 */
public class ChatDataModels {

    /**
     * Mô hình một cuộc trò chuyện (Cá nhân hoặc Nhóm)
     */
    public static class Conversation {
        private String id;
        private long dbId = -1L;
        private String title;
        private String subtitle;
        private String lastMessage;
        private String lastMessageTime;
        private Timestamp lastActivityAt;
        private int unreadCount;
        private boolean isGroup;
        private boolean isOnline;
        private boolean isEncrypted;
        private Color avatarColor;
        private String email;
        private String address;
        private long partnerId = -1L;
        private String partnerUsername;
        private long groupId = -1L;
        private boolean messagesLoaded = false;
        private List<ChatMessage> messages = new ArrayList<>();
        private List<String> members = new ArrayList<>();
        private List<GroupMember> groupMembers = new ArrayList<>();

        public static String directKey(long partnerId) {
            return "direct_" + partnerId;
        }

        public static String groupKey(long groupId) {
            return "group_" + groupId;
        }

        public Conversation(String id, String title, String subtitle, String lastMessage,
                            String lastMessageTime, int unreadCount, boolean isGroup,
                            boolean isOnline, boolean isEncrypted) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
            this.lastMessage = lastMessage;
            this.lastMessageTime = lastMessageTime;
            this.unreadCount = unreadCount;
            this.isGroup = isGroup;
            this.isOnline = isOnline;
            this.isEncrypted = isEncrypted;
            this.avatarColor = AvatarComponent.generateColor(title);
        }

        // Getters and Setters
        public String getId() { return id; }
        public void setId(String id) { this.id = id; }

        public long getDbId() {
            if (dbId > 0) return dbId;
            return isGroup ? groupId : partnerId;
        }
        public void setDbId(long dbId) { this.dbId = dbId; }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getSubtitle() { return subtitle; }
        public void setSubtitle(String subtitle) { this.subtitle = subtitle; }

        public String getLastMessage() { return lastMessage; }
        public void setLastMessage(String lastMessage) { this.lastMessage = lastMessage; }

        public String getLastMessageTime() { return lastMessageTime; }
        public void setLastMessageTime(String lastMessageTime) { this.lastMessageTime = lastMessageTime; }

        public Timestamp getLastActivityAt() { return lastActivityAt; }
        public void setLastActivityAt(Timestamp lastActivityAt) { this.lastActivityAt = lastActivityAt; }

        public int getUnreadCount() { return unreadCount; }
        public void setUnreadCount(int unreadCount) { this.unreadCount = unreadCount; }

        public boolean isGroup() { return isGroup; }
        public void setGroup(boolean group) { isGroup = group; }

        public boolean isOnline() { return isOnline; }
        public void setOnline(boolean online) { isOnline = online; }

        public boolean isEncrypted() { return isEncrypted; }
        public void setEncrypted(boolean encrypted) { isEncrypted = encrypted; }

        public Color getAvatarColor() { return avatarColor; }
        public void setAvatarColor(Color avatarColor) { this.avatarColor = avatarColor; }

        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }

        public String getAddress() { return address; }
        public void setAddress(String address) { this.address = address; }

        public long getPartnerId() { return partnerId; }
        public void setPartnerId(long partnerId) {
            this.partnerId = partnerId;
            if (!isGroup && partnerId > 0) {
                this.dbId = partnerId;
            }
        }

        public String getPartnerUsername() { return partnerUsername; }
        public void setPartnerUsername(String partnerUsername) { this.partnerUsername = partnerUsername; }

        public long getGroupId() { return groupId; }
        public void setGroupId(long groupId) {
            this.groupId = groupId;
            if (isGroup && groupId > 0) {
                this.dbId = groupId;
            }
        }

        public boolean isMessagesLoaded() { return messagesLoaded; }
        public void setMessagesLoaded(boolean messagesLoaded) { this.messagesLoaded = messagesLoaded; }

        public List<ChatMessage> getMessages() { return messages; }
        public void setMessages(List<ChatMessage> messages) { this.messages = messages; }

        public List<String> getMembers() { return members; }
        public void setMembers(List<String> members) {
            this.members = members;
            this.groupMembers.clear();
        }

        public List<GroupMember> getGroupMembers() {
            if (groupMembers.isEmpty() && !members.isEmpty()) {
                for (String m : members) {
                    boolean admin = m.toLowerCase().contains("admin") || m.toLowerCase().contains("trưởng nhóm");
                    String cleanName = m.replaceAll("\\(.*?\\)", "").trim();
                    String userTag = cleanName.toLowerCase().replace(" ", "_");
                    groupMembers.add(new GroupMember(userTag, cleanName, admin));
                }
            }
            return groupMembers;
        }

        public void setGroupMembers(List<GroupMember> groupMembers) {
            this.groupMembers = groupMembers;
            this.members.clear();
            for (GroupMember gm : groupMembers) {
                this.members.add(gm.getDisplayName() + (gm.isAdmin() ? " (Admin)" : ""));
            }
            this.subtitle = groupMembers.size() + " thành viên";
        }

        public void addGroupMember(GroupMember gm) {
            getGroupMembers().add(gm);
            this.members.add(gm.getDisplayName() + (gm.isAdmin() ? " (Admin)" : ""));
            this.subtitle = this.groupMembers.size() + " thành viên";
        }

        public boolean removeGroupMember(String usernameOrDisplayName) {
            GroupMember toRemove = null;
            for (GroupMember gm : getGroupMembers()) {
                if (gm.getUsername().equalsIgnoreCase(usernameOrDisplayName) ||
                        gm.getDisplayName().equalsIgnoreCase(usernameOrDisplayName)) {
                    toRemove = gm;
                    break;
                }
            }
            if (toRemove != null) {
                groupMembers.remove(toRemove);
                final String targetDisplay = toRemove.getDisplayName();
                members.removeIf(s -> s.contains(targetDisplay));
                this.subtitle = this.groupMembers.size() + " thành viên";
                return true;
            }
            return false;
        }

        public void setMemberAdmin(String usernameOrDisplayName, boolean admin) {
            for (GroupMember gm : getGroupMembers()) {
                if (gm.getUsername().equalsIgnoreCase(usernameOrDisplayName) ||
                        gm.getDisplayName().equalsIgnoreCase(usernameOrDisplayName)) {
                    gm.setAdmin(admin);
                    break;
                }
            }
            members.clear();
            for (GroupMember gm : groupMembers) {
                members.add(gm.getDisplayName() + (gm.isAdmin() ? " (Admin)" : ""));
            }
        }

        public boolean isUserAdmin(long userId) {
            if (userId <= 0) return false;
            for (GroupMember gm : getGroupMembers()) {
                if (gm.getUserId() == userId) {
                    return gm.isAdmin();
                }
            }
            return false;
        }

        public boolean isUserAdmin(String usernameOrDisplayName) {
            if (usernameOrDisplayName == null || usernameOrDisplayName.isBlank()) return false;
            for (GroupMember gm : getGroupMembers()) {
                if (gm.getUsername().equalsIgnoreCase(usernameOrDisplayName) ||
                        gm.getDisplayName().equalsIgnoreCase(usernameOrDisplayName)) {
                    return gm.isAdmin();
                }
            }
            return false;
        }
    }

    /**
     * Mô hình một tin nhắn trong cuộc trò chuyện
     */
    public static class ChatMessage {
        private long dbId = -1L;
        private long senderId = -1L;
        private long partnerId = -1L;
        private long groupId = -1L;
        private String senderName;
        private String content;
        private String timestamp;
        private Timestamp sentAt;
        private boolean isSelf;
        private boolean isEncrypted;
        private boolean decrypted;
        private String iv;
        private Integer keyVersion;

        public ChatMessage(String senderName, String content, String timestamp, boolean isSelf) {
            this(-1L, -1L, -1L, -1L, senderName, content, timestamp, null, isSelf, false, null, null);
        }

        public ChatMessage(long dbId, long senderId, long partnerId, long groupId,
                           String senderName, String content, String timestamp, Timestamp sentAt,
                           boolean isSelf, boolean isEncrypted, String iv, Integer keyVersion) {
            this.dbId = dbId;
            this.senderId = senderId;
            this.partnerId = partnerId;
            this.groupId = groupId;
            this.senderName = senderName;
            this.content = content;
            this.timestamp = timestamp;
            this.sentAt = sentAt;
            this.isSelf = isSelf;
            this.isEncrypted = isEncrypted;
            this.iv = iv;
            this.keyVersion = keyVersion;
        }

        public long getDbId() { return dbId; }
        public void setDbId(long dbId) { this.dbId = dbId; }

        public long getSenderId() { return senderId; }
        public void setSenderId(long senderId) { this.senderId = senderId; }

        public long getPartnerId() { return partnerId; }
        public void setPartnerId(long partnerId) { this.partnerId = partnerId; }

        public long getGroupId() { return groupId; }
        public void setGroupId(long groupId) { this.groupId = groupId; }

        public String getSenderName() { return senderName; }
        public void setSenderName(String senderName) { this.senderName = senderName; }

        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }

        public String getTimestamp() { return timestamp; }
        public void setTimestamp(String timestamp) { this.timestamp = timestamp; }

        public Timestamp getSentAt() { return sentAt; }
        public void setSentAt(Timestamp sentAt) { this.sentAt = sentAt; }

        public boolean isSelf() { return isSelf; }
        public void setSelf(boolean self) { isSelf = self; }

        public boolean isEncrypted() { return isEncrypted; }
        public void setEncrypted(boolean encrypted) { isEncrypted = encrypted; }

        public boolean isDecrypted() { return decrypted; }
        public void setDecrypted(boolean decrypted) { this.decrypted = decrypted; }

        public String getIv() { return iv; }
        public void setIv(String iv) { this.iv = iv; }

        public Integer getKeyVersion() { return keyVersion; }
        public void setKeyVersion(Integer keyVersion) { this.keyVersion = keyVersion; }
    }

    /**
     * Mô hình một người bạn trong danh sách bạn bè
     */
    public static class Friend {
        private long userId = -1L;
        private String username;
        private String fullName;
        private String email;
        private String address;
        private boolean isOnline;
        private String statusText;
        private Color avatarColor;

        public Friend(String username, String fullName, String email, boolean isOnline, String statusText) {
            this(-1L, username, fullName, email, null, isOnline, statusText);
        }

        public Friend(long userId, String username, String fullName, String email, String address,
                      boolean isOnline, String statusText) {
            this.userId = userId;
            this.username = username;
            this.fullName = fullName;
            this.email = email;
            this.address = address;
            this.isOnline = isOnline;
            this.statusText = statusText;
            this.avatarColor = AvatarComponent.generateColor(fullName);
        }

        public long getUserId() { return userId; }
        public void setUserId(long userId) { this.userId = userId; }
        public String getUsername() { return username; }
        public String getFullName() { return fullName; }
        public String getEmail() { return email; }
        public String getAddress() { return address; }
        public void setAddress(String address) { this.address = address; }
        public boolean isOnline() { return isOnline; }
        public void setOnline(boolean online) { isOnline = online; }
        public String getStatusText() { return statusText; }
        public void setStatusText(String statusText) { this.statusText = statusText; }
        public Color getAvatarColor() { return avatarColor; }
    }

    /**
     * Mô hình yêu cầu kết bạn
     */
    public static class FriendRequest {
        private long requestId = -1L;
        private long senderId = -1L;
        private String id;
        private String username;
        private String fullName;
        private String email;
        private String address;
        private String timeAgo;
        private String note;
        private Color avatarColor;

        public FriendRequest(String id, String username, String fullName, String timeAgo, String note) {
            this(-1L, -1L, id, username, fullName, null, null, timeAgo, note);
        }

        public FriendRequest(long requestId, long senderId, String username, String fullName,
                             String email, String address, String timeAgo, String note) {
            this(requestId, senderId, String.valueOf(requestId), username, fullName, email, address, timeAgo, note);
        }

        private FriendRequest(long requestId, long senderId, String id, String username, String fullName,
                              String email, String address, String timeAgo, String note) {
            this.requestId = requestId;
            this.senderId = senderId;
            this.id = id;
            this.username = username;
            this.fullName = fullName;
            this.email = email;
            this.address = address;
            this.timeAgo = timeAgo;
            this.note = note;
            this.avatarColor = AvatarComponent.generateColor(fullName);
        }

        public long getRequestId() { return requestId; }
        public long getSenderId() { return senderId; }
        public String getId() { return id; }
        public String getUsername() { return username; }
        public String getFullName() { return fullName; }
        public String getEmail() { return email; }
        public String getAddress() { return address; }
        public String getTimeAgo() { return timeAgo; }
        public String getNote() { return note; }
        public Color getAvatarColor() { return avatarColor; }
    }

    /**
     * Mô hình người dùng trong tìm kiếm hệ thống
     */
    public static class SearchUser {
        private long userId = -1L;
        private String username;
        private String fullName;
        private String email;
        private String location;
        private boolean isFriend;
        private boolean isPending;
        private boolean isIncomingRequest;
        private boolean isBlockedByMe;
        private boolean isOnline;
        private Color avatarColor;

        public SearchUser(String username, String fullName, String email, String location,
                          boolean isFriend, boolean isPending, boolean isOnline) {
            this(-1L, username, fullName, email, location, isFriend, isPending, false, false, isOnline);
        }

        public SearchUser(long userId, String username, String fullName, String email, String location,
                          boolean isFriend, boolean isPending, boolean isIncomingRequest,
                          boolean isBlockedByMe, boolean isOnline) {
            this.userId = userId;
            this.username = username;
            this.fullName = fullName;
            this.email = email;
            this.location = location;
            this.isFriend = isFriend;
            this.isPending = isPending;
            this.isIncomingRequest = isIncomingRequest;
            this.isBlockedByMe = isBlockedByMe;
            this.isOnline = isOnline;
            this.avatarColor = AvatarComponent.generateColor(fullName);
        }

        public long getUserId() { return userId; }
        public String getUsername() { return username; }
        public String getFullName() { return fullName; }
        public String getEmail() { return email; }
        public String getLocation() { return location; }
        public boolean isFriend() { return isFriend; }
        public void setFriend(boolean friend) { isFriend = friend; }
        public boolean isPending() { return isPending; }
        public void setPending(boolean pending) { isPending = pending; }
        public boolean isIncomingRequest() { return isIncomingRequest; }
        public void setIncomingRequest(boolean incomingRequest) { isIncomingRequest = incomingRequest; }
        public boolean isBlockedByMe() { return isBlockedByMe; }
        public void setBlockedByMe(boolean blockedByMe) { isBlockedByMe = blockedByMe; }
        public boolean isOnline() { return isOnline; }
        public void setOnline(boolean online) { isOnline = online; }
        public Color getAvatarColor() { return avatarColor; }
    }

    /**
     * Mô hình thành viên trong nhóm chat
     */
    public static class GroupMember {
        private long userId = -1L;
        private String username;
        private String displayName;
        private boolean isAdmin;
        private Color avatarColor;
        private boolean isOnline;

        public GroupMember(String username, String displayName, boolean isAdmin) {
            this(-1L, username, displayName, isAdmin, true);
        }

        public GroupMember(String username, String displayName, boolean isAdmin, boolean isOnline) {
            this(-1L, username, displayName, isAdmin, isOnline);
        }

        public GroupMember(long userId, String username, String displayName, boolean isAdmin, boolean isOnline) {
            this.userId = userId;
            this.username = username;
            this.displayName = displayName;
            this.isAdmin = isAdmin;
            this.isOnline = isOnline;
            this.avatarColor = AvatarComponent.generateColor(displayName);
        }

        public long getUserId() { return userId; }
        public void setUserId(long userId) { this.userId = userId; }

        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }

        public String getDisplayName() { return displayName; }
        public void setDisplayName(String displayName) { this.displayName = displayName; }

        public boolean isAdmin() { return isAdmin; }
        public void setAdmin(boolean admin) { isAdmin = admin; }

        public Color getAvatarColor() { return avatarColor; }
        public void setAvatarColor(Color avatarColor) { this.avatarColor = avatarColor; }

        public boolean isOnline() { return isOnline; }
        public void setOnline(boolean online) { isOnline = online; }

        public String getRoleBadgeText() {
            return isAdmin ? "Admin" : "Member";
        }
    }

    /**
     * Mô hình báo cáo vi phạm / spam
     */
    public static class SpamReport {
        private String targetId;
        private String targetName;
        private String reporter;
        private String reason;
        private String description;
        private boolean blocked;
        private String reportTime;
        private int attachedEvidenceCount;

        public SpamReport(String targetId, String targetName, String reporter,
                          String reason, String description, boolean blocked,
                          String reportTime, int attachedEvidenceCount) {
            this.targetId = targetId;
            this.targetName = targetName;
            this.reporter = reporter;
            this.reason = reason;
            this.description = description;
            this.blocked = blocked;
            this.reportTime = reportTime;
            this.attachedEvidenceCount = attachedEvidenceCount;
        }

        public String getTargetId() { return targetId; }
        public String getTargetName() { return targetName; }
        public String getReporter() { return reporter; }
        public String getReason() { return reason; }
        public String getDescription() { return description; }
        public boolean isBlocked() { return blocked; }
        public String getReportTime() { return reportTime; }
        public int getAttachedEvidenceCount() { return attachedEvidenceCount; }
    }

    /**
     * Mô hình kết quả tìm kiếm tin nhắn toàn cục (Global Message Search)
     */
    public static class GlobalSearchResult {
        private Conversation conversation;
        private ChatMessage message;
        private int messageIndex;
        private String matchSnippet;

        public GlobalSearchResult(Conversation conversation, ChatMessage message, int messageIndex, String matchSnippet) {
            this.conversation = conversation;
            this.message = message;
            this.messageIndex = messageIndex;
            this.matchSnippet = matchSnippet;
        }

        public Conversation getConversation() { return conversation; }
        public ChatMessage getMessage() { return message; }
        public int getMessageIndex() { return messageIndex; }
        public long getMessageDbId() { return message != null ? message.getDbId() : -1L; }
        public String getMatchSnippet() { return matchSnippet; }
    }
}
