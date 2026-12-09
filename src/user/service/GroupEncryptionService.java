package user.service;

import common.CryptoUtil;
import user.ChatDataModels;
import user.dao.GroupDAO;

import javax.crypto.SecretKey;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dịch vụ Mã hóa đầu cuối Nhóm chat — Group E2EE (U12g).
 *
 * <p>Cài đặt đầy đủ vòng đời mật mã thật bằng {@link CryptoUtil} ({@code RSA-2048 OAEP-SHA256} + {@code AES-256-GCM}):
 * <ul>
 *   <li><b>Khởi tạo / Bật E2EE:</b> Sinh khóa đối xứng nhóm AES-256, bọc bằng RSA {@code public_key}
 *       của từng thành viên và lưu vào bảng {@code group_keys (key_version = 1)}.</li>
 *   <li><b>Thêm thành viên:</b> Mở khóa Group Key hiện tại bằng {@link PrivateKey} của người thực hiện
 *       và bọc lại cho các thành viên mới.</li>
 *   <li><b>Xoay khóa (Key Rotation):</b> Khi Admin xóa thành viên khỏi nhóm mã hóa, sinh khóa AES-256 mới
 *       ở {@code key_version + 1} và chỉ phân phối cho các thành viên còn lại.</li>
 *   <li><b>Mã hóa &amp; Giải mã tin nhắn phía Client:</b> Mã hóa AES-256-GCM trước khi lưu DB &amp; gửi Socket;
 *       tự động mở khóa AES bằng {@link PrivateKey} trong {@link UserSession} để giải mã khi hiển thị và tìm kiếm.</li>
 * </ul>
 */
public class GroupEncryptionService {

    public static final String UNREADABLE_PLACEHOLDER = "[Không thể giải mã tin nhắn E2EE]";

    private static final GroupEncryptionService INSTANCE = new GroupEncryptionService();

    private final GroupDAO groupDAO;
    /** Bộ nhớ đệm khóa nhóm AES đã mở khóa theo key "{userId}:{groupId}:{keyVersion}". */
    private final ConcurrentHashMap<String, SecretKey> keyCache = new ConcurrentHashMap<>();

    public GroupEncryptionService() {
        this(new GroupDAO());
    }

    public GroupEncryptionService(GroupDAO groupDAO) {
        this.groupDAO = groupDAO != null ? groupDAO : new GroupDAO();
    }

    public static GroupEncryptionService getInstance() {
        return INSTANCE;
    }

    /**
     * Kết quả phân phối khóa nhóm AES-256 cho danh sách thành viên.
     */
    public static final class KeyDistributionResult {
        private final SecretKey groupKey;
        private final int keyVersion;
        private final List<Long> wrappedUserIds;
        private final List<String> missingPublicKeyUsernames;

        public KeyDistributionResult(
                SecretKey groupKey,
                int keyVersion,
                List<Long> wrappedUserIds,
                List<String> missingPublicKeyUsernames
        ) {
            this.groupKey = groupKey;
            this.keyVersion = keyVersion;
            this.wrappedUserIds = wrappedUserIds != null
                    ? Collections.unmodifiableList(new ArrayList<>(wrappedUserIds))
                    : Collections.emptyList();
            this.missingPublicKeyUsernames = missingPublicKeyUsernames != null
                    ? Collections.unmodifiableList(new ArrayList<>(missingPublicKeyUsernames))
                    : Collections.emptyList();
        }

        public SecretKey getGroupKey() { return groupKey; }
        public int getKeyVersion() { return keyVersion; }
        public List<Long> getWrappedUserIds() { return wrappedUserIds; }
        public List<String> getMissingPublicKeyUsernames() { return missingPublicKeyUsernames; }
    }

    /**
     * Khóa nhóm AES-256 hiện hành kèm số phiên bản {@code key_version}.
     */
    public static final class ActiveGroupKey {
        private final SecretKey secretKey;
        private final int keyVersion;

        public ActiveGroupKey(SecretKey secretKey, int keyVersion) {
            this.secretKey = secretKey;
            this.keyVersion = keyVersion;
        }

        public SecretKey getSecretKey() { return secretKey; }
        public int getKeyVersion() { return keyVersion; }
    }

    /**
     * Gói tin nhắn nhóm đã mã hóa phía Client (sẵn sàng lưu {@code messages} và gửi {@code CHAT_GROUP}).
     */
    public static final class EncryptedGroupMessage {
        private final String ciphertext;
        private final String iv;
        private final int keyVersion;

        public EncryptedGroupMessage(String ciphertext, String iv, int keyVersion) {
            this.ciphertext = ciphertext;
            this.iv = iv;
            this.keyVersion = keyVersion;
        }

        public String getCiphertext() { return ciphertext; }
        public String getIv() { return iv; }
        public int getKeyVersion() { return keyVersion; }
    }

    // =========================================================================
    // 1. Sinh khóa, bọc khóa & lưu vào group_keys trong transaction (U12g)
    // =========================================================================

    /**
     * Sinh một khóa nhóm {@code AES-256} mới, bọc bằng RSA {@code public_key} của từng thành viên
     * và ghi toàn bộ vào {@code group_keys} ở phiên bản {@code keyVersion} trong cùng {@link Connection}.
     */
    public static KeyDistributionResult generateAndStoreGroupKey(
            Connection conn,
            GroupDAO dao,
            long groupId,
            int keyVersion,
            List<GroupDAO.MemberKeyTarget> members
    ) throws SQLException, GeneralSecurityException {
        if (groupId <= 0 || keyVersion < 1) {
            throw new IllegalArgumentException("groupId hoặc keyVersion không hợp lệ.");
        }
        SecretKey groupKey = CryptoUtil.generateAesGroupKey();
        return distributeExistingGroupKey(conn, dao, groupId, keyVersion, groupKey, members);
    }

    /**
     * Bọc một khóa nhóm {@code AES-256} có sẵn bằng RSA {@code public_key} của từng thành viên
     * và lưu vào bảng {@code group_keys} tại {@code keyVersion}.
     */
    public static KeyDistributionResult distributeExistingGroupKey(
            Connection conn,
            GroupDAO dao,
            long groupId,
            int keyVersion,
            SecretKey groupKey,
            List<GroupDAO.MemberKeyTarget> targets
    ) throws SQLException, GeneralSecurityException {
        if (groupKey == null) {
            throw new IllegalArgumentException("Khóa nhóm AES không được null.");
        }
        Map<Long, String> wrappedByUserId = new LinkedHashMap<>();
        List<Long> wrappedUserIds = new ArrayList<>();
        List<String> missingPublicKeys = new ArrayList<>();

        if (targets != null) {
            for (GroupDAO.MemberKeyTarget target : targets) {
                if (target == null) continue;
                if (!target.hasPublicKey()) {
                    missingPublicKeys.add(target.getUsername());
                    continue;
                }
                String wrapped = CryptoUtil.wrapGroupKey(groupKey, target.getPublicKey());
                wrappedByUserId.put(target.getUserId(), wrapped);
                wrappedUserIds.add(target.getUserId());
            }
        }

        if (wrappedByUserId.isEmpty()) {
            throw new IllegalStateException(
                    "Không có thành viên nào sở hữu khóa công khai RSA hợp lệ để thiết lập mã hóa nhóm E2EE.");
        }

        dao.saveGroupKeysBatch(conn, groupId, keyVersion, wrappedByUserId);
        return new KeyDistributionResult(groupKey, keyVersion, wrappedUserIds, missingPublicKeys);
    }

    // =========================================================================
    // 2. Quản lý bộ nhớ đệm & Mở khóa (Unwrap) Group Key bằng PrivateKey
    // =========================================================================

    public void putCachedKey(long userId, long groupId, int keyVersion, SecretKey key) {
        if (userId > 0 && groupId > 0 && keyVersion >= 1 && key != null) {
            keyCache.put(cacheKey(userId, groupId, keyVersion), key);
        }
    }

    /**
     * Xóa toàn bộ khóa cache của một nhóm cụ thể (gọi sau khi xoay khóa / đổi trạng thái E2EE).
     */
    public void invalidateGroup(long groupId) {
        if (groupId <= 0) return;
        String marker = ":" + groupId + ":";
        keyCache.keySet().removeIf(k -> k.contains(marker));
    }

    /**
     * Xóa toàn bộ bộ nhớ đệm khóa nhóm khi đăng xuất hoặc chuyển tài khoản.
     */
    public void clearCache() {
        keyCache.clear();
    }

    /**
     * Mở khóa Group Key AES-256 theo {@code (groupId, userId, keyVersion)} bằng {@link PrivateKey}.
     * Ưu tiên lấy từ bộ nhớ đệm, nếu chưa có sẽ truy vấn bảng {@code group_keys}.
     *
     * @return {@link SecretKey} AES-256, hoặc {@code null} nếu người dùng không có quyền đọc phiên bản khóa này.
     */
    public SecretKey unwrapGroupKey(long groupId, long userId, int keyVersion, PrivateKey userPrivateKey)
            throws SQLException {
        if (groupId <= 0 || userId <= 0 || keyVersion < 1 || userPrivateKey == null) {
            return null;
        }
        String ck = cacheKey(userId, groupId, keyVersion);
        SecretKey cached = keyCache.get(ck);
        if (cached != null) {
            return cached;
        }

        String wrappedBase64 = groupDAO.getEncryptedGroupKey(groupId, userId, keyVersion);
        if (wrappedBase64 == null || wrappedBase64.isBlank()) {
            return null;
        }
        try {
            SecretKey unwrapped = CryptoUtil.unwrapGroupKey(wrappedBase64, userPrivateKey);
            keyCache.put(ck, unwrapped);
            return unwrapped;
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            return null;
        }
    }

    /**
     * Mở khóa Group Key sử dụng một {@link Connection} có sẵn (dùng bên trong transaction thêm thành viên).
     */
    public SecretKey unwrapGroupKeyWithConnection(
            Connection conn, long groupId, long userId, int keyVersion, PrivateKey userPrivateKey)
            throws SQLException {
        if (groupId <= 0 || userId <= 0 || keyVersion < 1 || userPrivateKey == null) {
            return null;
        }
        String ck = cacheKey(userId, groupId, keyVersion);
        SecretKey cached = keyCache.get(ck);
        if (cached != null) {
            return cached;
        }

        String wrappedBase64 = groupDAO.getEncryptedGroupKey(conn, groupId, userId, keyVersion);
        if (wrappedBase64 == null || wrappedBase64.isBlank()) {
            return null;
        }
        try {
            SecretKey unwrapped = CryptoUtil.unwrapGroupKey(wrappedBase64, userPrivateKey);
            keyCache.put(ck, unwrapped);
            return unwrapped;
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            return null;
        }
    }

    /**
     * Tải trước toàn bộ phiên bản khóa của {@code userId} cho một nhóm {@code groupId} vào cache trong 1 truy vấn.
     */
    public void preloadGroupKeysForGroup(long groupId, long userId, PrivateKey userPrivateKey) throws SQLException {
        if (groupId <= 0 || userId <= 0 || userPrivateKey == null) {
            return;
        }
        Map<Integer, String> wrappedMap = groupDAO.getEncryptedGroupKeysForGroup(groupId, userId);
        for (Map.Entry<Integer, String> entry : wrappedMap.entrySet()) {
            int version = entry.getKey();
            String ck = cacheKey(userId, groupId, version);
            if (keyCache.containsKey(ck)) {
                continue;
            }
            try {
                SecretKey unwrapped = CryptoUtil.unwrapGroupKey(entry.getValue(), userPrivateKey);
                keyCache.put(ck, unwrapped);
            } catch (GeneralSecurityException | IllegalArgumentException ignored) {
                // Bỏ qua phiên bản khóa không khớp PrivateKey hiện tại (ví dụ sau reset mật khẩu)
            }
        }
    }

    /**
     * Tải trước toàn bộ khóa nhóm của {@code userId} trên tất cả các nhóm trong 1 truy vấn
     * (dùng cho Tìm kiếm toàn cục U11g và tải danh sách hội thoại Sidebar).
     */
    public void preloadAllGroupKeysForUser(long userId, PrivateKey userPrivateKey) throws SQLException {
        if (userId <= 0 || userPrivateKey == null) {
            return;
        }
        List<GroupDAO.GroupKeyRecord> records = groupDAO.getAllEncryptedGroupKeysForUser(userId);
        for (GroupDAO.GroupKeyRecord rec : records) {
            String ck = cacheKey(userId, rec.getGroupId(), rec.getKeyVersion());
            if (keyCache.containsKey(ck)) {
                continue;
            }
            try {
                SecretKey unwrapped = CryptoUtil.unwrapGroupKey(rec.getEncryptedGroupKey(), userPrivateKey);
                keyCache.put(ck, unwrapped);
            } catch (GeneralSecurityException | IllegalArgumentException ignored) {
            }
        }
    }

    /**
     * Lấy khóa nhóm AES-256 ở phiên bản mới nhất ({@code MAX(key_version)}) cho người dùng hiện tại.
     */
    public ActiveGroupKey getActiveGroupKey(long groupId, long userId, PrivateKey userPrivateKey)
            throws SQLException {
        if (groupId <= 0 || userId <= 0) {
            throw new IllegalArgumentException("Thông tin nhóm hoặc người dùng không hợp lệ.");
        }
        if (userPrivateKey == null) {
            throw new IllegalStateException(
                    "Không tìm thấy khóa bí mật RSA (PrivateKey) trong phiên hiện tại. Vui lòng đăng nhập lại.");
        }

        int latestVersion = groupDAO.getLatestKeyVersion(groupId);
        if (latestVersion < 1) {
            throw new IllegalStateException("Nhóm này chưa được khởi tạo khóa mã hóa E2EE.");
        }

        SecretKey key = unwrapGroupKey(groupId, userId, latestVersion, userPrivateKey);
        if (key == null) {
            throw new IllegalStateException(
                    "Bạn không có quyền truy cập khóa mã hóa phiên bản mới nhất (v" + latestVersion
                            + ") của nhóm này.");
        }
        return new ActiveGroupKey(key, latestVersion);
    }

    /**
     * Đồng bộ phân phối khóa nhóm hiện hành cho các thành viên đang ở trong nhóm
     * đã có {@code users.public_key} (ví dụ tài khoản mẫu vừa đăng nhập lần đầu) nhưng chưa có
     * dòng tương ứng trong {@code group_keys}. Không bao giờ phân phối cho người đã bị xóa khỏi nhóm.
     *
     * @return số thành viên vừa được bổ sung khóa.
     */
    public int syncMissingMemberKeys(long groupId, long actorUserId, PrivateKey actorPrivateKey) {
        if (groupId <= 0 || actorUserId <= 0 || actorPrivateKey == null) {
            return 0;
        }
        try {
            if (!groupDAO.isGroupEncrypted(groupId)) {
                return 0;
            }
            int latestVersion = groupDAO.getLatestKeyVersion(groupId);
            if (latestVersion < 1) {
                return 0;
            }
            List<GroupDAO.MemberKeyTarget> missing = groupDAO.getMembersMissingGroupKey(groupId, latestVersion);
            if (missing.isEmpty()) {
                return 0;
            }
            SecretKey activeKey = unwrapGroupKey(groupId, actorUserId, latestVersion, actorPrivateKey);
            if (activeKey == null) {
                return 0;
            }
            Map<Long, String> wrappedMap = new LinkedHashMap<>();
            for (GroupDAO.MemberKeyTarget target : missing) {
                if (target.hasPublicKey()) {
                    try {
                        wrappedMap.put(target.getUserId(), CryptoUtil.wrapGroupKey(activeKey, target.getPublicKey()));
                    } catch (GeneralSecurityException | IllegalArgumentException ignored) {
                    }
                }
            }
            if (!wrappedMap.isEmpty()) {
                groupDAO.saveGroupKeysBatch(groupId, latestVersion, wrappedMap);
                return wrappedMap.size();
            }
        } catch (SQLException ignored) {
        }
        return 0;
    }

    // =========================================================================
    // 3. Mã hóa & Giải mã tin nhắn nhóm E2EE phía Client (U12g)
    // =========================================================================

    /**
     * Mã hóa văn bản rõ của tin nhắn nhóm bằng khóa {@code AES-256-GCM} hiện hành phía Client
     * trước khi lưu vào PostgreSQL ({@code messages}) và gửi qua Socket ({@code CHAT_GROUP}).
     */
    public EncryptedGroupMessage encryptGroupMessage(
            long groupId, long senderId, PrivateKey senderPrivateKey, String plaintext)
            throws SQLException, GeneralSecurityException {
        if (plaintext == null || plaintext.trim().isEmpty()) {
            throw new IllegalArgumentException("Nội dung tin nhắn không được để trống.");
        }
        ActiveGroupKey active = getActiveGroupKey(groupId, senderId, senderPrivateKey);

        // Đồng bộ best-effort khóa cho thành viên mẫu vừa đăng nhập lần đầu (nếu có)
        syncMissingMemberKeys(groupId, senderId, senderPrivateKey);

        CryptoUtil.EncryptedPayload payload = CryptoUtil.encryptMessage(plaintext.trim(), active.getSecretKey());
        return new EncryptedGroupMessage(payload.getCiphertext(), payload.getIv(), active.getKeyVersion());
    }

    /**
     * Phiên bản tiện lợi lấy {@code userId} và {@link PrivateKey} trực tiếp từ {@link UserSession}.
     */
    public EncryptedGroupMessage encryptGroupMessageForCurrentUser(long groupId, String plaintext)
            throws SQLException, GeneralSecurityException {
        UserSession session = UserSession.getInstance();
        return encryptGroupMessage(groupId, session.getCurrentUserId(), session.getPrivateKey(), plaintext);
    }

    /**
     * Giải mã một tin nhắn nhóm E2EE từ ciphertext Base64 + IV + {@code key_version}.
     *
     * @return nội dung văn bản gốc UTF-8 nếu giải mã thành công, hoặc {@code null} nếu không có khóa / giải mã lỗi.
     */
    public String decryptGroupMessage(
            long groupId,
            long userId,
            PrivateKey userPrivateKey,
            String ciphertextBase64,
            String ivBase64,
            Integer keyVersion
    ) {
        if (groupId <= 0 || userId <= 0 || userPrivateKey == null
                || ciphertextBase64 == null || ciphertextBase64.isBlank()
                || ivBase64 == null || ivBase64.isBlank()
                || keyVersion == null || keyVersion < 1) {
            return null;
        }
        try {
            SecretKey groupKey = unwrapGroupKey(groupId, userId, keyVersion, userPrivateKey);
            if (groupKey == null) {
                return null;
            }
            return CryptoUtil.decryptMessage(ciphertextBase64, ivBase64, groupKey);
        } catch (SQLException | GeneralSecurityException | IllegalArgumentException ex) {
            return null;
        }
    }

    /**
     * Giải mã một tin nhắn nhóm E2EE, trả về chuỗi thông báo dự phòng nếu người dùng không có quyền/khóa giải mã.
     */
    public String decryptGroupMessageOrPlaceholder(
            long groupId,
            long userId,
            PrivateKey userPrivateKey,
            String ciphertextBase64,
            String ivBase64,
            Integer keyVersion
    ) {
        String plain = decryptGroupMessage(groupId, userId, userPrivateKey, ciphertextBase64, ivBase64, keyVersion);
        return plain != null ? plain : UNREADABLE_PLACEHOLDER;
    }

    /**
     * Giải mã hàng loạt danh sách tin nhắn nhóm trong bộ nhớ (chỉ 1 truy vấn nạp {@code group_keys} cho cả danh sách).
     * Nội dung giải mã được gán trực tiếp vào {@link ChatDataModels.ChatMessage#setContent(String)} để hiển thị &amp; tìm kiếm.
     */
    public void decryptMessagesInPlace(
            long groupId,
            long userId,
            PrivateKey userPrivateKey,
            List<ChatDataModels.ChatMessage> messages
    ) {
        if (messages == null || messages.isEmpty() || groupId <= 0) {
            return;
        }
        boolean hasEncrypted = false;
        for (ChatDataModels.ChatMessage msg : messages) {
            if (msg != null && msg.isEncrypted() && !msg.isDecrypted()) {
                hasEncrypted = true;
                break;
            }
        }
        if (!hasEncrypted) {
            return;
        }

        if (userId > 0 && userPrivateKey != null) {
            try {
                preloadGroupKeysForGroup(groupId, userId, userPrivateKey);
            } catch (SQLException ignored) {
            }
        }

        for (ChatDataModels.ChatMessage msg : messages) {
            if (msg == null || !msg.isEncrypted() || msg.isDecrypted()) {
                continue;
            }
            String plain = decryptGroupMessage(
                    groupId,
                    userId,
                    userPrivateKey,
                    msg.getContent(),
                    msg.getIv(),
                    msg.getKeyVersion()
            );
            if (plain != null) {
                msg.setContent(plain);
                msg.setDecrypted(true);
            } else {
                msg.setContent(UNREADABLE_PLACEHOLDER);
                msg.setDecrypted(false);
            }
        }
    }

    private static String cacheKey(long userId, long groupId, int keyVersion) {
        return userId + ":" + groupId + ":" + keyVersion;
    }
}
