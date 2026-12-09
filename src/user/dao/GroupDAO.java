package user.dao;

import common.DBConnection;
import user.ChatDataModels;
import user.service.GroupEncryptionService;

import javax.crypto.SecretKey;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Lớp truy xuất cơ sở dữ liệu (DAO) cho nghiệp vụ Nhóm chat (U12a–U12f)
 * và lưu trữ khóa mã hóa nhóm đầu cuối {@code group_keys} (U12g).
 *
 * <p>Quy chuẩn bắt buộc:
 * <ul>
 *   <li>100% truy vấn sử dụng {@link PreparedStatement} chống SQL Injection.</li>
 *   <li>Tạo nhóm (U12a): bắt buộc có tối thiểu 1 thành viên khác ngoài người tạo;
 *       người tạo là {@code admin}, các thành viên mới là {@code member}.</li>
 *   <li>Xóa thành viên (U12e): <b>chỉ Admin nhóm mới được phép</b> — kiểm tra chặt trong DB
 *       trước khi xóa; nếu nhóm đang bật E2EE thì tự động xoay khóa ({@code key_version + 1})
 *       và chỉ phân phối cho các thành viên còn lại (U12g).</li>
 *   <li>Mọi thao tác đa bảng đều thực thi trong 1 giao dịch nguyên tử (transaction).</li>
 * </ul>
 */
public class GroupDAO {

    private static final int MAX_GROUP_NAME_LENGTH = 100;

    /**
     * Thông tin người dùng kèm {@code public_key} RSA-2048 để phục vụ bọc khóa nhóm E2EE.
     */
    public static class MemberKeyTarget {
        private final long userId;
        private final String username;
        private final String fullName;
        private final String publicKey;

        public MemberKeyTarget(long userId, String username, String fullName, String publicKey) {
            this.userId = userId;
            this.username = username;
            this.fullName = fullName;
            this.publicKey = publicKey;
        }

        public long getUserId() { return userId; }
        public String getUsername() { return username; }
        public String getFullName() { return fullName; }
        public String getPublicKey() { return publicKey; }

        public String getDisplayName() {
            return (fullName != null && !fullName.isBlank()) ? fullName : username;
        }

        public boolean hasPublicKey() {
            return publicKey != null && !publicKey.isBlank();
        }
    }

    /**
     * Bản ghi khóa nhóm đã bọc từ bảng {@code group_keys}.
     */
    public static class GroupKeyRecord {
        private final long groupId;
        private final long userId;
        private final String encryptedGroupKey;
        private final int keyVersion;

        public GroupKeyRecord(long groupId, long userId, String encryptedGroupKey, int keyVersion) {
            this.groupId = groupId;
            this.userId = userId;
            this.encryptedGroupKey = encryptedGroupKey;
            this.keyVersion = keyVersion;
        }

        public long getGroupId() { return groupId; }
        public long getUserId() { return userId; }
        public String getEncryptedGroupKey() { return encryptedGroupKey; }
        public int getKeyVersion() { return keyVersion; }
    }

    /**
     * Kết quả trả về sau các thao tác thay đổi nhóm (tạo nhóm, thêm/xóa thành viên, bật E2EE...).
     */
    public static class GroupMutationResult {
        private final ChatDataModels.Conversation conversation;
        private final List<Long> affectedUserIds;
        private final Integer keyVersion;
        private final boolean keyRotated;
        private final List<String> missingPublicKeyUsernames;

        public GroupMutationResult(
                ChatDataModels.Conversation conversation,
                List<Long> affectedUserIds,
                Integer keyVersion,
                boolean keyRotated,
                List<String> missingPublicKeyUsernames
        ) {
            this.conversation = conversation;
            this.affectedUserIds = affectedUserIds != null
                    ? Collections.unmodifiableList(new ArrayList<>(affectedUserIds))
                    : Collections.emptyList();
            this.keyVersion = keyVersion;
            this.keyRotated = keyRotated;
            this.missingPublicKeyUsernames = missingPublicKeyUsernames != null
                    ? Collections.unmodifiableList(new ArrayList<>(missingPublicKeyUsernames))
                    : Collections.emptyList();
        }

        public ChatDataModels.Conversation getConversation() { return conversation; }
        public List<Long> getAffectedUserIds() { return affectedUserIds; }
        public Integer getKeyVersion() { return keyVersion; }
        public boolean isKeyRotated() { return keyRotated; }
        public List<String> getMissingPublicKeyUsernames() { return missingPublicKeyUsernames; }
    }

    // =========================================================================
    // 1. U12a & U12g: Tạo nhóm chat mới (tối thiểu 1 thành viên khác)
    // =========================================================================

    /**
     * Tạo nhóm chat mới trong 1 giao dịch nguyên tử:
     * <ul>
     *   <li>Kiểm tra tên nhóm hợp lệ và có tối thiểu 1 thành viên khác (tồn tại, chưa bị xóa).</li>
     *   <li>Gán người tạo là {@code admin}, các thành viên còn lại là {@code member}.</li>
     *   <li>Nếu {@code encrypted == true}: sinh khóa nhóm AES-256-GCM mới, bọc bằng RSA {@code public_key}
     *       của từng thành viên lưu vào {@code group_keys (key_version = 1)}.</li>
     * </ul>
     *
     * @param creatorId      ID người tạo nhóm (sẽ là {@code admin}).
     * @param groupName      tên nhóm chat (không rỗng, tối đa 100 ký tự).
     * @param otherMemberIds danh sách ID các thành viên khác (bắt buộc tối thiểu 1 người hợp lệ).
     * @param encrypted      {@code true} để kích hoạt mã hóa đầu cuối E2EE ngay khi tạo.
     * @param onlineUserIds  tập ID các user đang online để gắn vào model UI trả về.
     * @return {@link GroupMutationResult} chứa {@link ChatDataModels.Conversation} vừa tạo và thông tin khóa.
     */
    public GroupMutationResult createGroup(
            long creatorId,
            String groupName,
            Collection<Long> otherMemberIds,
            boolean encrypted,
            Set<Long> onlineUserIds
    ) throws SQLException, GeneralSecurityException {
        if (creatorId <= 0) {
            throw new IllegalArgumentException("Thông tin người tạo nhóm không hợp lệ.");
        }
        String cleanName = validateGroupName(groupName);
        if (otherMemberIds == null || otherMemberIds.isEmpty()) {
            throw new IllegalArgumentException("Khi tạo nhóm bắt buộc phải thêm tối thiểu 1 thành viên khác.");
        }

        Set<Long> requestedOtherIds = new LinkedHashSet<>();
        for (Long id : otherMemberIds) {
            if (id != null && id > 0 && id != creatorId) {
                requestedOtherIds.add(id);
            }
        }
        if (requestedOtherIds.isEmpty()) {
            throw new IllegalArgumentException("Khi tạo nhóm bắt buộc phải chọn ít nhất 1 thành viên khác ngoài bạn.");
        }

        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Kiểm tra người tạo và các thành viên đều tồn tại và chưa soft-delete
                Set<Long> allRequestedIds = new LinkedHashSet<>();
                allRequestedIds.add(creatorId);
                allRequestedIds.addAll(requestedOtherIds);

                List<MemberKeyTarget> resolvedUsers = getUsersPublicKeysByIds(conn, allRequestedIds);
                Map<Long, MemberKeyTarget> userMap = new LinkedHashMap<>();
                for (MemberKeyTarget u : resolvedUsers) {
                    userMap.put(u.getUserId(), u);
                }

                MemberKeyTarget creator = userMap.get(creatorId);
                if (creator == null) {
                    conn.rollback();
                    throw new IllegalStateException("Tài khoản người tạo nhóm không tồn tại hoặc đã bị xóa.");
                }

                List<MemberKeyTarget> validOthers = new ArrayList<>();
                for (Long otherId : requestedOtherIds) {
                    MemberKeyTarget m = userMap.get(otherId);
                    if (m != null) {
                        validOthers.add(m);
                    }
                }
                if (validOthers.isEmpty()) {
                    conn.rollback();
                    throw new IllegalArgumentException("Không tìm thấy thành viên hợp lệ nào để tạo nhóm.");
                }

                // 1. Thêm bản ghi vào chat_groups
                long groupId;
                Timestamp createdAt;
                String insertGroupSql = "INSERT INTO chat_groups (name, created_by, is_encrypted) "
                        + "VALUES (?, ?, ?) RETURNING id, created_at";
                try (PreparedStatement ps = conn.prepareStatement(insertGroupSql)) {
                    ps.setString(1, cleanName);
                    ps.setLong(2, creatorId);
                    ps.setBoolean(3, encrypted);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            conn.rollback();
                            throw new SQLException("Không nhận được ID nhóm sau khi tạo.");
                        }
                        groupId = rs.getLong("id");
                        createdAt = rs.getTimestamp("created_at");
                    }
                }

                // 2. Thêm người tạo là admin và các thành viên khác là member
                String insertMemberSql = "INSERT INTO group_members (group_id, user_id, role) "
                        + "VALUES (?, ?, CAST(? AS group_member_role))";
                try (PreparedStatement ps = conn.prepareStatement(insertMemberSql)) {
                    ps.setLong(1, groupId);
                    ps.setLong(2, creatorId);
                    ps.setString(3, "admin");
                    ps.addBatch();

                    for (MemberKeyTarget member : validOthers) {
                        ps.setLong(1, groupId);
                        ps.setLong(2, member.getUserId());
                        ps.setString(3, "member");
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }

                // 3. Nếu bật E2EE: sinh Group Key AES-256 và bọc bằng RSA Public Key của từng thành viên (key_version = 1)
                Integer keyVersion = null;
                List<String> missingPublicKeys = Collections.emptyList();
                SecretKey generatedAesKey = null;

                if (encrypted) {
                    if (!creator.hasPublicKey()) {
                        conn.rollback();
                        throw new IllegalStateException(
                                "Tài khoản của bạn chưa có khóa công khai RSA để bật mã hóa nhóm E2EE. Vui lòng đăng nhập lại.");
                    }
                    List<MemberKeyTarget> allMembers = new ArrayList<>();
                    allMembers.add(creator);
                    allMembers.addAll(validOthers);

                    GroupEncryptionService.KeyDistributionResult dist =
                            GroupEncryptionService.generateAndStoreGroupKey(conn, this, groupId, 1, allMembers);
                    keyVersion = dist.getKeyVersion();
                    missingPublicKeys = dist.getMissingPublicKeyUsernames();
                    generatedAesKey = dist.getGroupKey();
                }

                List<ChatDataModels.GroupMember> members = loadGroupMembers(conn, groupId, onlineSet);
                conn.commit();

                // Nạp sẵn khóa vừa sinh vào cache cho người tạo
                if (generatedAesKey != null && keyVersion != null) {
                    GroupEncryptionService.getInstance().putCachedKey(creatorId, groupId, keyVersion, generatedAesKey);
                }

                ChatDataModels.Conversation conv = buildGroupConversationModel(
                        groupId, cleanName, encrypted, createdAt, members, "(Chưa có tin nhắn)", "");
                List<Long> addedMemberIds = new ArrayList<>();
                for (MemberKeyTarget m : validOthers) {
                    addedMemberIds.add(m.getUserId());
                }

                return new GroupMutationResult(conv, addedMemberIds, keyVersion, false, missingPublicKeys);
            } catch (SQLException | GeneralSecurityException | RuntimeException ex) {
                rollbackQuietly(conn);
                throw ex;
            }
        }
    }

    // =========================================================================
    // 2. U12b: Đổi tên nhóm chat
    // =========================================================================

    /**
     * Đổi tên nhóm chat trong bảng {@code chat_groups} (yêu cầu người thực hiện đang là thành viên nhóm).
     *
     * @param groupId     ID nhóm chat.
     * @param actorUserId ID người thực hiện.
     * @param newName     tên nhóm mới.
     * @return tên nhóm mới đã chuẩn hóa.
     */
    public String renameGroup(long groupId, long actorUserId, String newName) throws SQLException {
        if (groupId <= 0 || actorUserId <= 0) {
            throw new IllegalArgumentException("Thông tin nhóm hoặc người dùng không hợp lệ.");
        }
        String cleanName = validateGroupName(newName);

        try (Connection conn = DBConnection.getConnection()) {
            if (!isGroupMember(conn, groupId, actorUserId)) {
                throw new SecurityException("Bạn không phải là thành viên của nhóm này nên không thể đổi tên nhóm.");
            }

            String sql = "UPDATE chat_groups SET name = ? WHERE id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, cleanName);
                ps.setLong(2, groupId);
                int updated = ps.executeUpdate();
                if (updated == 0) {
                    throw new IllegalStateException("Không tìm thấy nhóm chat để đổi tên.");
                }
            }
            return cleanName;
        }
    }

    // =========================================================================
    // 3. U12c & U12g: Thêm thành viên mới vào nhóm (bọc Group Key hiện tại nếu E2EE)
    // =========================================================================

    /**
     * Thêm một hoặc nhiều thành viên mới vào nhóm với vai trò {@code member}.
     * Nếu nhóm đang bật E2EE ({@code chat_groups.is_encrypted = true}), tự động giải mã Group Key
     * phiên bản mới nhất bằng {@code actorPrivateKey} và bọc lại cho từng thành viên mới vào {@code group_keys}.
     *
     * @param groupId         ID nhóm chat.
     * @param actorUserId     ID thành viên thực hiện thêm.
     * @param newMemberIds    danh sách ID người dùng mới cần thêm.
     * @param actorPrivateKey {@link PrivateKey} của người thực hiện (bắt buộc khi nhóm đang bật E2EE).
     * @param onlineUserIds   tập ID các user đang online để cập nhật model UI.
     */
    public GroupMutationResult addMembers(
            long groupId,
            long actorUserId,
            Collection<Long> newMemberIds,
            PrivateKey actorPrivateKey,
            Set<Long> onlineUserIds
    ) throws SQLException, GeneralSecurityException {
        if (groupId <= 0 || actorUserId <= 0) {
            throw new IllegalArgumentException("Thông tin nhóm hoặc người dùng không hợp lệ.");
        }
        if (newMemberIds == null || newMemberIds.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn ít nhất 1 thành viên để thêm vào nhóm.");
        }

        Set<Long> candidateIds = new LinkedHashSet<>();
        for (Long id : newMemberIds) {
            if (id != null && id > 0) {
                candidateIds.add(id);
            }
        }
        if (candidateIds.isEmpty()) {
            throw new IllegalArgumentException("Danh sách thành viên mới không hợp lệ.");
        }

        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (!isGroupMember(conn, groupId, actorUserId)) {
                    conn.rollback();
                    throw new SecurityException("Bạn không còn là thành viên của nhóm này.");
                }

                GroupHeaderRow header = loadGroupHeaderForUpdate(conn, groupId);
                if (header == null) {
                    conn.rollback();
                    throw new IllegalStateException("Nhóm chat không còn tồn tại.");
                }

                // Loại bỏ các user đã là thành viên
                Set<Long> existingIds = new LinkedHashSet<>(getGroupMemberIds(conn, groupId));
                List<Long> toAddIds = new ArrayList<>();
                for (Long cid : candidateIds) {
                    if (!existingIds.contains(cid)) {
                        toAddIds.add(cid);
                    }
                }
                if (toAddIds.isEmpty()) {
                    conn.rollback();
                    throw new IllegalArgumentException("Tất cả người dùng được chọn đã là thành viên của nhóm.");
                }

                List<MemberKeyTarget> resolvedNewMembers = getUsersPublicKeysByIds(conn, toAddIds);
                if (resolvedNewMembers.isEmpty()) {
                    conn.rollback();
                    throw new IllegalArgumentException("Không tìm thấy tài khoản hợp lệ nào để thêm vào nhóm.");
                }

                String insertSql = "INSERT INTO group_members (group_id, user_id, role) "
                        + "VALUES (?, ?, 'member'::group_member_role) "
                        + "ON CONFLICT (group_id, user_id) DO NOTHING";
                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    for (MemberKeyTarget member : resolvedNewMembers) {
                        ps.setLong(1, groupId);
                        ps.setLong(2, member.getUserId());
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }

                Integer distributedVersion = null;
                List<String> missingPublicKeys = Collections.emptyList();

                if (header.encrypted) {
                    int latestVersion = getLatestKeyVersion(conn, groupId);
                    if (latestVersion >= 1) {
                        if (actorPrivateKey == null) {
                            conn.rollback();
                            throw new IllegalStateException(
                                    "Thiếu khóa bí mật RSA trong phiên hiện tại để phân phối khóa nhóm E2EE cho thành viên mới.");
                        }
                        SecretKey currentGroupKey = GroupEncryptionService.getInstance()
                                .unwrapGroupKeyWithConnection(conn, groupId, actorUserId, latestVersion, actorPrivateKey);
                        if (currentGroupKey == null) {
                            conn.rollback();
                            throw new IllegalStateException(
                                    "Bạn chưa có khóa giải mã phiên bản hiện tại của nhóm (v" + latestVersion
                                            + ") để chia sẻ cho thành viên mới.");
                        }

                        GroupEncryptionService.KeyDistributionResult dist =
                                GroupEncryptionService.distributeExistingGroupKey(
                                        conn, this, groupId, latestVersion, currentGroupKey, resolvedNewMembers);
                        distributedVersion = dist.getKeyVersion();
                        missingPublicKeys = dist.getMissingPublicKeyUsernames();
                    } else {
                        // Nhóm bật cờ is_encrypted nhưng chưa có khóa nào -> khởi tạo key_version = 1 cho toàn bộ thành viên
                        List<MemberKeyTarget> allMembers = getGroupMemberPublicKeys(conn, groupId);
                        GroupEncryptionService.KeyDistributionResult dist =
                                GroupEncryptionService.generateAndStoreGroupKey(conn, this, groupId, 1, allMembers);
                        distributedVersion = dist.getKeyVersion();
                        missingPublicKeys = dist.getMissingPublicKeyUsernames();
                    }
                }

                List<ChatDataModels.GroupMember> updatedMembers = loadGroupMembers(conn, groupId, onlineSet);
                conn.commit();

                List<Long> addedIds = new ArrayList<>();
                for (MemberKeyTarget m : resolvedNewMembers) {
                    addedIds.add(m.getUserId());
                }
                ChatDataModels.Conversation conv = buildGroupConversationModel(
                        groupId, header.name, header.encrypted, header.createdAt, updatedMembers, null, null);
                return new GroupMutationResult(conv, addedIds, distributedVersion, false, missingPublicKeys);
            } catch (SQLException | GeneralSecurityException | RuntimeException ex) {
                rollbackQuietly(conn);
                throw ex;
            }
        }
    }

    // =========================================================================
    // 4. U12d: Gán / gỡ quyền Admin nhóm
    // =========================================================================

    /**
     * Gán hoặc gỡ quyền {@code admin} cho một thành viên trong nhóm (chỉ Admin nhóm hiện tại được thao tác).
     */
    public List<ChatDataModels.GroupMember> updateMemberRole(
            long groupId,
            long actorUserId,
            long targetUserId,
            boolean makeAdmin,
            Set<Long> onlineUserIds
    ) throws SQLException {
        if (groupId <= 0 || actorUserId <= 0 || targetUserId <= 0) {
            throw new IllegalArgumentException("Thông tin nhóm hoặc thành viên không hợp lệ.");
        }
        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (!isGroupAdmin(conn, groupId, actorUserId)) {
                    conn.rollback();
                    throw new SecurityException("Chỉ Quản trị viên (Admin) nhóm mới có quyền phân quyền thành viên!");
                }
                if (!isGroupMember(conn, groupId, targetUserId)) {
                    conn.rollback();
                    throw new IllegalStateException("Thành viên này không còn thuộc nhóm chat.");
                }
                if (!makeAdmin) {
                    int adminCount = countGroupAdmins(conn, groupId);
                    boolean targetIsAdmin = isGroupAdmin(conn, groupId, targetUserId);
                    if (targetIsAdmin && adminCount <= 1) {
                        conn.rollback();
                        throw new IllegalStateException("Nhóm chat phải có ít nhất 1 Quản trị viên (Admin).");
                    }
                }

                String sql = "UPDATE group_members SET role = CAST(? AS group_member_role) "
                        + "WHERE group_id = ? AND user_id = ?";
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, makeAdmin ? "admin" : "member");
                    ps.setLong(2, groupId);
                    ps.setLong(3, targetUserId);
                    ps.executeUpdate();
                }

                List<ChatDataModels.GroupMember> updated = loadGroupMembers(conn, groupId, onlineSet);
                conn.commit();
                return updated;
            } catch (SQLException | RuntimeException ex) {
                rollbackQuietly(conn);
                throw ex;
            }
        }
    }

    // =========================================================================
    // 5. U12e & U12g (Key Rotation): Xóa thành viên — CHỈ ADMIN ĐƯỢC XÓA
    // =========================================================================

    /**
     * Xóa một thành viên khỏi nhóm chat.
     *
     * <p><b>Kiểm tra quyền nghiêm ngặt (AGENTS.md 3.6 &amp; PRD U12e):</b>
     * Kiểm tra trực tiếp trong bảng {@code group_members} rằng {@code actorUserId} đang có {@code role = 'admin'}.
     * Nếu không phải Admin nhóm, ném {@link SecurityException} ngay lập tức.
     *
     * <p><b>Xoay khóa E2EE tự động (Key Rotation — U12g):</b>
     * Nếu nhóm đang bật {@code is_encrypted = true}, sau khi xóa {@code targetUserId} khỏi {@code group_members},
     * tự động sinh khóa nhóm AES-256 mới với {@code key_version = latestVersion + 1} và <b>chỉ phân phối</b>
     * cho các thành viên còn lại trong nhóm (thành viên bị xóa không thể giải mã tin nhắn mới).
     */
    public GroupMutationResult removeMember(
            long groupId,
            long actorUserId,
            long targetUserId,
            Set<Long> onlineUserIds
    ) throws SQLException, GeneralSecurityException {
        if (groupId <= 0 || actorUserId <= 0 || targetUserId <= 0) {
            throw new IllegalArgumentException("Thông tin nhóm hoặc thành viên không hợp lệ.");
        }
        if (actorUserId == targetUserId) {
            throw new IllegalArgumentException("Vui lòng sử dụng chức năng Rời nhóm nếu bạn muốn tự rời khỏi nhóm.");
        }

        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Kiểm tra quyền Admin nhóm chặt chẽ ở tầng DAO/DB (U12e)
                if (!isGroupAdmin(conn, groupId, actorUserId)) {
                    conn.rollback();
                    throw new SecurityException("Chỉ Quản trị viên (Admin) nhóm mới có quyền xóa thành viên khỏi nhóm!");
                }

                GroupHeaderRow header = loadGroupHeaderForUpdate(conn, groupId);
                if (header == null) {
                    conn.rollback();
                    throw new IllegalStateException("Nhóm chat không còn tồn tại.");
                }

                // Xóa thành viên khỏi group_members
                String deleteSql = "DELETE FROM group_members WHERE group_id = ? AND user_id = ?";
                int deleted;
                try (PreparedStatement ps = conn.prepareStatement(deleteSql)) {
                    ps.setLong(1, groupId);
                    ps.setLong(2, targetUserId);
                    deleted = ps.executeUpdate();
                }
                if (deleted == 0) {
                    conn.rollback();
                    throw new IllegalStateException("Thành viên này không còn nằm trong nhóm.");
                }

                // Nếu nhóm đang bật E2EE -> Key Rotation (key_version + 1) chỉ cho các thành viên còn lại
                Integer newKeyVersion = null;
                boolean rotated = false;
                List<String> missingPublicKeys = Collections.emptyList();
                SecretKey rotatedAesKey = null;

                if (header.encrypted) {
                    List<MemberKeyTarget> remainingMembers = getGroupMemberPublicKeys(conn, groupId);
                    if (!remainingMembers.isEmpty()) {
                        int nextVersion = Math.max(1, getLatestKeyVersion(conn, groupId) + 1);
                        GroupEncryptionService.KeyDistributionResult dist =
                                GroupEncryptionService.generateAndStoreGroupKey(
                                        conn, this, groupId, nextVersion, remainingMembers);
                        newKeyVersion = dist.getKeyVersion();
                        rotated = true;
                        missingPublicKeys = dist.getMissingPublicKeyUsernames();
                        rotatedAesKey = dist.getGroupKey();
                    }
                }

                List<ChatDataModels.GroupMember> updatedMembers = loadGroupMembers(conn, groupId, onlineSet);
                conn.commit();

                // Làm mới cache khóa nhóm cục bộ sau Key Rotation
                if (rotated) {
                    GroupEncryptionService.getInstance().invalidateGroup(groupId);
                    if (rotatedAesKey != null && newKeyVersion != null) {
                        GroupEncryptionService.getInstance().putCachedKey(actorUserId, groupId, newKeyVersion, rotatedAesKey);
                    }
                }

                ChatDataModels.Conversation conv = buildGroupConversationModel(
                        groupId, header.name, header.encrypted, header.createdAt, updatedMembers, null, null);

                return new GroupMutationResult(
                        conv,
                        Collections.singletonList(targetUserId),
                        newKeyVersion,
                        rotated,
                        missingPublicKeys
                );
            } catch (SQLException | GeneralSecurityException | RuntimeException ex) {
                rollbackQuietly(conn);
                throw ex;
            }
        }
    }

    // =========================================================================
    // 6. Rời nhóm chat (tự động chuyển quyền Admin & xoay khóa E2EE nếu cần)
    // =========================================================================

    /**
     * Cho phép người dùng tự rời khỏi nhóm chat.
     * Nếu người rời đi là Admin cuối cùng và vẫn còn thành viên khác, tự động thăng cấp
     * thành viên tham gia sớm nhất lên {@code admin}. Nếu nhóm bật E2EE, tự động xoay khóa
     * ({@code key_version + 1}) cho các thành viên còn lại.
     */
    public GroupMutationResult leaveGroup(long groupId, long userId)
            throws SQLException, GeneralSecurityException {
        if (groupId <= 0 || userId <= 0) {
            throw new IllegalArgumentException("Thông tin nhóm hoặc người dùng không hợp lệ.");
        }

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                GroupHeaderRow header = loadGroupHeaderForUpdate(conn, groupId);
                if (header == null) {
                    conn.rollback();
                    throw new IllegalStateException("Nhóm chat không còn tồn tại.");
                }

                String deleteSql = "DELETE FROM group_members WHERE group_id = ? AND user_id = ?";
                int deleted;
                try (PreparedStatement ps = conn.prepareStatement(deleteSql)) {
                    ps.setLong(1, groupId);
                    ps.setLong(2, userId);
                    deleted = ps.executeUpdate();
                }
                if (deleted == 0) {
                    conn.rollback();
                    throw new IllegalStateException("Bạn không còn là thành viên của nhóm này.");
                }

                List<Long> remainingIds = getGroupMemberIds(conn, groupId);
                if (!remainingIds.isEmpty() && countGroupAdmins(conn, groupId) == 0) {
                    String promoteSql = "UPDATE group_members SET role = 'admin'::group_member_role "
                            + "WHERE group_id = ? AND user_id = ( "
                            + "    SELECT user_id FROM group_members WHERE group_id = ? "
                            + "    ORDER BY joined_at ASC, user_id ASC LIMIT 1 "
                            + ")";
                    try (PreparedStatement ps = conn.prepareStatement(promoteSql)) {
                        ps.setLong(1, groupId);
                        ps.setLong(2, groupId);
                        ps.executeUpdate();
                    }
                }

                Integer newKeyVersion = null;
                boolean rotated = false;
                List<String> missingPublicKeys = Collections.emptyList();

                if (header.encrypted && !remainingIds.isEmpty()) {
                    List<MemberKeyTarget> remainingMembers = getGroupMemberPublicKeys(conn, groupId);
                    if (!remainingMembers.isEmpty()) {
                        int nextVersion = Math.max(1, getLatestKeyVersion(conn, groupId) + 1);
                        GroupEncryptionService.KeyDistributionResult dist =
                                GroupEncryptionService.generateAndStoreGroupKey(
                                        conn, this, groupId, nextVersion, remainingMembers);
                        newKeyVersion = dist.getKeyVersion();
                        rotated = true;
                        missingPublicKeys = dist.getMissingPublicKeyUsernames();
                    }
                }

                conn.commit();
                GroupEncryptionService.getInstance().invalidateGroup(groupId);

                return new GroupMutationResult(
                        null,
                        remainingIds,
                        newKeyVersion,
                        rotated,
                        missingPublicKeys
                );
            } catch (SQLException | GeneralSecurityException | RuntimeException ex) {
                rollbackQuietly(conn);
                throw ex;
            }
        }
    }

    // =========================================================================
    // 7. U12g: Bật / Tắt mã hóa đầu cuối E2EE cho nhóm
    // =========================================================================

    /**
     * Bật hoặc tắt chế độ mã hóa đầu cuối E2EE ({@code chat_groups.is_encrypted}) cho nhóm chat.
     * <ul>
     *   <li>Khi bật ({@code enable = true}): sinh khóa AES-256 mới ({@code key_version = 1} nếu chưa từng bật,
     *       hoặc {@code latestVersion + 1} nếu bật lại), bọc bằng RSA {@code public_key} của tất cả thành viên
     *       hiện tại, lưu vào {@code group_keys} và đặt {@code chat_groups.is_encrypted = TRUE}.</li>
     *   <li>Khi tắt ({@code enable = false}): đặt {@code chat_groups.is_encrypted = FALSE} (giữ nguyên
     *       {@code group_keys} cũ để vẫn giải mã được lịch sử tin nhắn đã mã hóa trước đó).</li>
     * </ul>
     */
    public GroupMutationResult setGroupEncrypted(
            long groupId,
            long actorUserId,
            boolean enable,
            Set<Long> onlineUserIds
    ) throws SQLException, GeneralSecurityException {
        if (groupId <= 0 || actorUserId <= 0) {
            throw new IllegalArgumentException("Thông tin nhóm hoặc người dùng không hợp lệ.");
        }
        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (!isGroupAdmin(conn, groupId, actorUserId)) {
                    conn.rollback();
                    throw new SecurityException("Chỉ Quản trị viên (Admin) nhóm mới có quyền bật hoặc tắt mã hóa E2EE!");
                }

                GroupHeaderRow header = loadGroupHeaderForUpdate(conn, groupId);
                if (header == null) {
                    conn.rollback();
                    throw new IllegalStateException("Nhóm chat không còn tồn tại.");
                }

                Integer keyVersion = null;
                boolean rotated = false;
                List<String> missingPublicKeys = Collections.emptyList();
                SecretKey newAesKey = null;

                if (enable) {
                    List<MemberKeyTarget> members = getGroupMemberPublicKeys(conn, groupId);
                    MemberKeyTarget actor = null;
                    for (MemberKeyTarget m : members) {
                        if (m.getUserId() == actorUserId) {
                            actor = m;
                            break;
                        }
                    }
                    if (actor == null || !actor.hasPublicKey()) {
                        conn.rollback();
                        throw new IllegalStateException(
                                "Tài khoản của bạn chưa có khóa công khai RSA để kích hoạt mã hóa nhóm E2EE.");
                    }

                    int latestVersion = getLatestKeyVersion(conn, groupId);
                    int nextVersion = (latestVersion <= 0) ? 1 : (latestVersion + 1);
                    GroupEncryptionService.KeyDistributionResult dist =
                            GroupEncryptionService.generateAndStoreGroupKey(
                                    conn, this, groupId, nextVersion, members);
                    keyVersion = dist.getKeyVersion();
                    rotated = latestVersion >= 1;
                    missingPublicKeys = dist.getMissingPublicKeyUsernames();
                    newAesKey = dist.getGroupKey();
                }

                String updateSql = "UPDATE chat_groups SET is_encrypted = ? WHERE id = ?";
                try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                    ps.setBoolean(1, enable);
                    ps.setLong(2, groupId);
                    ps.executeUpdate();
                }

                List<ChatDataModels.GroupMember> updatedMembers = loadGroupMembers(conn, groupId, onlineSet);
                List<Long> memberIds = getGroupMemberIds(conn, groupId);
                conn.commit();

                if (enable) {
                    GroupEncryptionService.getInstance().invalidateGroup(groupId);
                    if (newAesKey != null && keyVersion != null) {
                        GroupEncryptionService.getInstance().putCachedKey(actorUserId, groupId, keyVersion, newAesKey);
                    }
                }

                ChatDataModels.Conversation conv = buildGroupConversationModel(
                        groupId, header.name, enable, header.createdAt, updatedMembers, null, null);
                return new GroupMutationResult(conv, memberIds, keyVersion, rotated, missingPublicKeys);
            } catch (SQLException | GeneralSecurityException | RuntimeException ex) {
                rollbackQuietly(conn);
                throw ex;
            }
        }
    }

    // =========================================================================
    // 8. Truy vấn thông tin nhóm, quyền hạn & khóa E2EE
    // =========================================================================

    /**
     * Tải đầy đủ thông tin metadata và danh sách thành viên của một nhóm chat.
     */
    public ChatDataModels.Conversation getGroupConversation(
            long groupId, long currentUserId, Set<Long> onlineUserIds) throws SQLException {
        if (groupId <= 0) {
            return null;
        }
        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();

        try (Connection conn = DBConnection.getConnection()) {
            if (currentUserId > 0 && !isGroupMember(conn, groupId, currentUserId)) {
                return null;
            }
            GroupHeaderRow header = loadGroupHeader(conn, groupId);
            if (header == null) {
                return null;
            }
            List<ChatDataModels.GroupMember> members = loadGroupMembers(conn, groupId, onlineSet);
            return buildGroupConversationModel(
                    groupId, header.name, header.encrypted, header.createdAt, members, null, null);
        }
    }

    public List<ChatDataModels.GroupMember> getGroupMembers(long groupId, Set<Long> onlineUserIds)
            throws SQLException {
        if (groupId <= 0) {
            return Collections.emptyList();
        }
        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();
        try (Connection conn = DBConnection.getConnection()) {
            return loadGroupMembers(conn, groupId, onlineSet);
        }
    }

    public List<Long> getGroupMemberIds(long groupId) throws SQLException {
        if (groupId <= 0) {
            return Collections.emptyList();
        }
        try (Connection conn = DBConnection.getConnection()) {
            return getGroupMemberIds(conn, groupId);
        }
    }

    public boolean isGroupMember(long groupId, long userId) throws SQLException {
        if (groupId <= 0 || userId <= 0) {
            return false;
        }
        try (Connection conn = DBConnection.getConnection()) {
            return isGroupMember(conn, groupId, userId);
        }
    }

    public boolean isGroupAdmin(long groupId, long userId) throws SQLException {
        if (groupId <= 0 || userId <= 0) {
            return false;
        }
        try (Connection conn = DBConnection.getConnection()) {
            return isGroupAdmin(conn, groupId, userId);
        }
    }

    public boolean isGroupEncrypted(long groupId) throws SQLException {
        if (groupId <= 0) {
            return false;
        }
        String sql = "SELECT is_encrypted FROM chat_groups WHERE id = ? LIMIT 1";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean("is_encrypted");
            }
        }
    }

    /**
     * Lấy phiên bản khóa lớn nhất hiện có trong bảng {@code group_keys} cho {@code groupId}
     * (trả về {@code 0} nếu nhóm chưa có khóa E2EE nào).
     */
    public int getLatestKeyVersion(long groupId) throws SQLException {
        if (groupId <= 0) {
            return 0;
        }
        try (Connection conn = DBConnection.getConnection()) {
            return getLatestKeyVersion(conn, groupId);
        }
    }

    public int getLatestKeyVersion(Connection conn, long groupId) throws SQLException {
        String sql = "SELECT COALESCE(MAX(key_version), 0) AS max_ver FROM group_keys WHERE group_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt("max_ver") : 0;
            }
        }
    }

    /**
     * Lấy chuỗi {@code encrypted_group_key} Base64 cho cặp {@code (groupId, userId, keyVersion)}.
     */
    public String getEncryptedGroupKey(long groupId, long userId, int keyVersion) throws SQLException {
        if (groupId <= 0 || userId <= 0 || keyVersion < 1) {
            return null;
        }
        try (Connection conn = DBConnection.getConnection()) {
            return getEncryptedGroupKey(conn, groupId, userId, keyVersion);
        }
    }

    public String getEncryptedGroupKey(Connection conn, long groupId, long userId, int keyVersion)
            throws SQLException {
        String sql = "SELECT encrypted_group_key FROM group_keys "
                + "WHERE group_id = ? AND user_id = ? AND key_version = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            ps.setLong(2, userId);
            ps.setInt(3, keyVersion);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString("encrypted_group_key") : null;
            }
        }
    }

    /**
     * Tải toàn bộ các phiên bản khóa đã bọc của {@code userId} trong một nhóm {@code groupId}.
     *
     * @return map {@code keyVersion -> encryptedGroupKeyBase64}.
     */
    public Map<Integer, String> getEncryptedGroupKeysForGroup(long groupId, long userId) throws SQLException {
        if (groupId <= 0 || userId <= 0) {
            return Collections.emptyMap();
        }
        String sql = "SELECT key_version, encrypted_group_key FROM group_keys "
                + "WHERE group_id = ? AND user_id = ? ORDER BY key_version ASC";
        Map<Integer, String> map = new HashMap<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    map.put(rs.getInt("key_version"), rs.getString("encrypted_group_key"));
                }
            }
        }
        return map;
    }

    /**
     * Tải toàn bộ bản ghi khóa nhóm của {@code userId} trên tất cả các nhóm (phục vụ Tìm kiếm toàn cục U11g &amp; tải danh sách hội thoại).
     */
    public List<GroupKeyRecord> getAllEncryptedGroupKeysForUser(long userId) throws SQLException {
        if (userId <= 0) {
            return Collections.emptyList();
        }
        String sql = "SELECT group_id, user_id, encrypted_group_key, key_version "
                + "FROM group_keys WHERE user_id = ? ORDER BY group_id, key_version";
        List<GroupKeyRecord> list = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new GroupKeyRecord(
                            rs.getLong("group_id"),
                            rs.getLong("user_id"),
                            rs.getString("encrypted_group_key"),
                            rs.getInt("key_version")
                    ));
                }
            }
        }
        return list;
    }

    /**
     * Tìm các thành viên hiện tại trong nhóm đã có {@code users.public_key} nhưng chưa có bản ghi
     * trong {@code group_keys} cho phiên bản {@code keyVersion} (ví dụ tài khoản mẫu vừa đăng nhập lần đầu).
     */
    public List<MemberKeyTarget> getMembersMissingGroupKey(long groupId, int keyVersion) throws SQLException {
        if (groupId <= 0 || keyVersion < 1) {
            return Collections.emptyList();
        }
        String sql = "SELECT u.id, u.username, u.full_name, u.public_key "
                + "FROM group_members gm "
                + "JOIN users u ON u.id = gm.user_id "
                + "WHERE gm.group_id = ? "
                + "  AND u.deleted_at IS NULL "
                + "  AND u.public_key IS NOT NULL AND trim(u.public_key) <> '' "
                + "  AND NOT EXISTS ( "
                + "      SELECT 1 FROM group_keys gk "
                + "      WHERE gk.group_id = gm.group_id AND gk.user_id = gm.user_id AND gk.key_version = ? "
                + "  )";
        List<MemberKeyTarget> result = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            ps.setInt(2, keyVersion);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new MemberKeyTarget(
                            rs.getLong("id"),
                            rs.getString("username"),
                            rs.getString("full_name"),
                            rs.getString("public_key")
                    ));
                }
            }
        }
        return result;
    }

    /**
     * Lưu một loạt khóa nhóm đã bọc vào bảng {@code group_keys} trong cùng một {@link Connection}.
     */
    public void saveGroupKeysBatch(Connection conn, long groupId, int keyVersion, Map<Long, String> wrappedByUserId)
            throws SQLException {
        if (wrappedByUserId == null || wrappedByUserId.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO group_keys (group_id, user_id, encrypted_group_key, key_version) "
                + "VALUES (?, ?, ?, ?) "
                + "ON CONFLICT (group_id, user_id, key_version) "
                + "DO UPDATE SET encrypted_group_key = EXCLUDED.encrypted_group_key";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (Map.Entry<Long, String> entry : wrappedByUserId.entrySet()) {
                ps.setLong(1, groupId);
                ps.setLong(2, entry.getKey());
                ps.setString(3, entry.getValue());
                ps.setInt(4, keyVersion);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /**
     * Lưu khóa nhóm đã bọc vào bảng {@code group_keys} với kết nối riêng (dùng cho đồng bộ khóa thành viên).
     */
    public void saveGroupKeysBatch(long groupId, int keyVersion, Map<Long, String> wrappedByUserId)
            throws SQLException {
        if (wrappedByUserId == null || wrappedByUserId.isEmpty()) {
            return;
        }
        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                saveGroupKeysBatch(conn, groupId, keyVersion, wrappedByUserId);
                conn.commit();
            } catch (SQLException ex) {
                rollbackQuietly(conn);
                throw ex;
            }
        }
    }

    // =========================================================================
    // 9. Tra cứu người dùng theo username để chọn thành viên nhóm (U12a, U12c)
    // =========================================================================

    /**
     * Tìm một người dùng hoạt động theo {@code username} (không phân biệt hoa/thường, bỏ tiền tố '@'),
     * đồng thời đảm bảo người đó không phải {@code currentUserId} và không chặn {@code currentUserId}.
     */
    public MemberKeyTarget findSelectableUserByUsername(long currentUserId, String username) throws SQLException {
        if (username == null || username.isBlank()) {
            return null;
        }
        String clean = username.trim().replaceFirst("^@", "");
        if (clean.isEmpty()) {
            return null;
        }
        String sql = "SELECT u.id, u.username, u.full_name, u.public_key "
                + "FROM users u "
                + "WHERE lower(u.username) = lower(?) "
                + "  AND u.deleted_at IS NULL "
                + "  AND u.id <> ? "
                + "  AND NOT EXISTS ( "
                + "      SELECT 1 FROM blocked_users b "
                + "      WHERE b.blocker_id = u.id AND b.blocked_id = ? "
                + "  ) "
                + "LIMIT 1";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, clean);
            ps.setLong(2, currentUserId);
            ps.setLong(3, currentUserId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new MemberKeyTarget(
                            rs.getLong("id"),
                            rs.getString("username"),
                            rs.getString("full_name"),
                            rs.getString("public_key")
                    );
                }
            }
        }
        return null;
    }

    /**
     * Chuyển đổi danh sách {@code username} (hoặc chuỗi định dạng {@code "Họ Tên (@username)"})
     * sang danh sách {@code users.id} thật trong PostgreSQL.
     */
    public List<Long> resolveUserIdsFromEntries(Collection<String> entries) throws SQLException {
        if (entries == null || entries.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> usernames = new LinkedHashSet<>();
        for (String entry : entries) {
            String uname = extractUsername(entry);
            if (uname != null && !uname.isBlank()) {
                usernames.add(uname.toLowerCase());
            }
        }
        if (usernames.isEmpty()) {
            return Collections.emptyList();
        }

        StringBuilder placeholders = new StringBuilder();
        List<String> unameList = new ArrayList<>(usernames);
        for (int i = 0; i < unameList.size(); i++) {
            if (i > 0) placeholders.append(", ");
            placeholders.append('?');
        }

        String sql = "SELECT id, lower(username) AS uname FROM users "
                + "WHERE deleted_at IS NULL AND lower(username) IN (" + placeholders + ")";
        Map<String, Long> idByLowerUname = new HashMap<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < unameList.size(); i++) {
                ps.setString(i + 1, unameList.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    idByLowerUname.put(rs.getString("uname"), rs.getLong("id"));
                }
            }
        }

        List<Long> resolved = new ArrayList<>();
        for (String uname : unameList) {
            Long id = idByLowerUname.get(uname);
            if (id != null && id > 0) {
                resolved.add(id);
            }
        }
        return resolved;
    }

    /**
     * Trích xuất {@code username} từ chuỗi hiển thị {@code "Nguyễn Văn An (@an_nguyen)"} hoặc {@code "@an_nguyen"}.
     */
    public static String extractUsername(String displayEntry) {
        if (displayEntry == null) {
            return null;
        }
        String trimmed = displayEntry.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        int start = trimmed.lastIndexOf("(@");
        int end = trimmed.indexOf(')', start);
        if (start >= 0 && end > start + 2) {
            return trimmed.substring(start + 2, end).trim();
        }
        if (trimmed.startsWith("@")) {
            return trimmed.substring(1).trim();
        }
        return trimmed;
    }

    // =========================================================================
    // Helper nội bộ trong Connection
    // =========================================================================

    public List<MemberKeyTarget> getGroupMemberPublicKeys(Connection conn, long groupId) throws SQLException {
        String sql = "SELECT u.id, u.username, u.full_name, u.public_key "
                + "FROM group_members gm "
                + "JOIN users u ON u.id = gm.user_id "
                + "WHERE gm.group_id = ? AND u.deleted_at IS NULL "
                + "ORDER BY CASE WHEN gm.role = 'admin' THEN 0 ELSE 1 END, u.id ASC";
        List<MemberKeyTarget> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new MemberKeyTarget(
                            rs.getLong("id"),
                            rs.getString("username"),
                            rs.getString("full_name"),
                            rs.getString("public_key")
                    ));
                }
            }
        }
        return list;
    }

    public List<MemberKeyTarget> getUsersPublicKeysByIds(Connection conn, Collection<Long> userIds)
            throws SQLException {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> idList = new ArrayList<>(new LinkedHashSet<>(userIds));
        StringBuilder placeholders = new StringBuilder();
        for (int i = 0; i < idList.size(); i++) {
            if (i > 0) placeholders.append(", ");
            placeholders.append('?');
        }
        String sql = "SELECT id, username, full_name, public_key "
                + "FROM users WHERE deleted_at IS NULL AND id IN (" + placeholders + ")";
        List<MemberKeyTarget> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < idList.size(); i++) {
                ps.setLong(i + 1, idList.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new MemberKeyTarget(
                            rs.getLong("id"),
                            rs.getString("username"),
                            rs.getString("full_name"),
                            rs.getString("public_key")
                    ));
                }
            }
        }
        return list;
    }

    private List<Long> getGroupMemberIds(Connection conn, long groupId) throws SQLException {
        String sql = "SELECT user_id FROM group_members WHERE group_id = ? ORDER BY joined_at ASC, user_id ASC";
        List<Long> ids = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong("user_id"));
                }
            }
        }
        return ids;
    }

    private List<ChatDataModels.GroupMember> loadGroupMembers(
            Connection conn, long groupId, Set<Long> onlineSet) throws SQLException {
        String sql = "SELECT u.id AS user_id, u.username, u.full_name, gm.role::text AS role "
                + "FROM group_members gm "
                + "JOIN users u ON u.id = gm.user_id "
                + "WHERE gm.group_id = ? AND u.deleted_at IS NULL "
                + "ORDER BY CASE WHEN gm.role = 'admin' THEN 0 ELSE 1 END, "
                + "         u.first_name COLLATE \"vi_icu\", u.username";
        List<ChatDataModels.GroupMember> members = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long uid = rs.getLong("user_id");
                    String uname = rs.getString("username");
                    String fullName = rs.getString("full_name");
                    boolean isAdmin = "admin".equalsIgnoreCase(rs.getString("role"));
                    String display = (fullName != null && !fullName.isBlank()) ? fullName : uname;
                    members.add(new ChatDataModels.GroupMember(uid, uname, display, isAdmin, onlineSet.contains(uid)));
                }
            }
        }
        return members;
    }

    private boolean isGroupMember(Connection conn, long groupId, long userId) throws SQLException {
        String sql = "SELECT 1 FROM group_members WHERE group_id = ? AND user_id = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private boolean isGroupAdmin(Connection conn, long groupId, long userId) throws SQLException {
        String sql = "SELECT 1 FROM group_members "
                + "WHERE group_id = ? AND user_id = ? AND role = 'admin'::group_member_role LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private int countGroupAdmins(Connection conn, long groupId) throws SQLException {
        String sql = "SELECT COUNT(*) AS cnt FROM group_members "
                + "WHERE group_id = ? AND role = 'admin'::group_member_role";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt("cnt") : 0;
            }
        }
    }

    private static class GroupHeaderRow {
        final long id;
        final String name;
        final boolean encrypted;
        final Timestamp createdAt;

        GroupHeaderRow(long id, String name, boolean encrypted, Timestamp createdAt) {
            this.id = id;
            this.name = name;
            this.encrypted = encrypted;
            this.createdAt = createdAt;
        }
    }

    private GroupHeaderRow loadGroupHeader(Connection conn, long groupId) throws SQLException {
        String sql = "SELECT id, name, is_encrypted, created_at FROM chat_groups WHERE id = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return new GroupHeaderRow(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getBoolean("is_encrypted"),
                        rs.getTimestamp("created_at")
                );
            }
        }
    }

    private GroupHeaderRow loadGroupHeaderForUpdate(Connection conn, long groupId) throws SQLException {
        String sql = "SELECT id, name, is_encrypted, created_at FROM chat_groups WHERE id = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return new GroupHeaderRow(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getBoolean("is_encrypted"),
                        rs.getTimestamp("created_at")
                );
            }
        }
    }

    private static ChatDataModels.Conversation buildGroupConversationModel(
            long groupId,
            String name,
            boolean encrypted,
            Timestamp createdAt,
            List<ChatDataModels.GroupMember> members,
            String lastMessage,
            String lastMessageTime
    ) {
        ChatDataModels.Conversation conv = new ChatDataModels.Conversation(
                ChatDataModels.Conversation.groupKey(groupId),
                name,
                members.size() + " thành viên",
                lastMessage != null ? lastMessage : "(Chưa có tin nhắn)",
                lastMessageTime != null ? lastMessageTime : "",
                0,
                true,
                true,
                encrypted
        );
        conv.setDbId(groupId);
        conv.setGroupId(groupId);
        conv.setLastActivityAt(createdAt);
        conv.setGroupMembers(new ArrayList<>(members));
        return conv;
    }

    private static String validateGroupName(String groupName) {
        if (groupName == null || groupName.trim().isEmpty()) {
            throw new IllegalArgumentException("Tên nhóm chat không được để trống.");
        }
        String clean = groupName.trim();
        if (clean.length() > MAX_GROUP_NAME_LENGTH) {
            throw new IllegalArgumentException("Tên nhóm chat không được vượt quá " + MAX_GROUP_NAME_LENGTH + " ký tự.");
        }
        return clean;
    }

    private static void rollbackQuietly(Connection conn) {
        if (conn != null) {
            try {
                conn.rollback();
            } catch (SQLException ignored) {
            }
        }
    }
}
