package common;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chương trình tự kiểm thử (Self-Test) cho toàn bộ gói lõi dùng chung {@code src/common/}.
 *
 * <p>Cách chạy từ thư mục gốc {@code Java-final-project}:
 * <pre>{@code
 * javac -encoding UTF-8 -d bin -cp "lib/*" src/common/*.java
 * java -Dfile.encoding=UTF-8 -cp "bin;lib/*" common.CommonSelfTest
 * }</pre>
 *
 * <p>Các tham số dòng lệnh tùy chọn:
 * <ul>
 *   <li>{@code --test-llm} : Gọi thử API LLM thật ({@code suggestReplies} và {@code rewriteMessage}).</li>
 *   <li>{@code --test-email [dia_chi_email]} : Gửi thử 1 email khôi phục mật khẩu thật qua SMTP
 *       (mặc định gửi tới chính {@code mail.user} nếu không truyền địa chỉ).</li>
 *   <li>{@code --sync-seed-sql} : Sinh lại các chuỗi hash PBKDF2 mới cho 7 tài khoản seed trong {@code script/chat_app.sql}.</li>
 *   <li>{@code --all} : Chạy toàn bộ bao gồm cả {@code --test-llm} và {@code --test-email}.</li>
 * </ul>
 */
public class CommonSelfTest {

    private static final Map<String, String> SEED_DEMO_PASSWORDS = new LinkedHashMap<>();

    static {
        SEED_DEMO_PASSWORDS.put("admin", "admin123");
        SEED_DEMO_PASSWORDS.put("an_nguyen", "user123");
        SEED_DEMO_PASSWORDS.put("binh_tran", "user123");
        SEED_DEMO_PASSWORDS.put("chau_le", "user123");
        SEED_DEMO_PASSWORDS.put("dung_pham", "user123");
        SEED_DEMO_PASSWORDS.put("em_hoang", "user123");
        SEED_DEMO_PASSWORDS.put("giang_vo", "user123");
    }

    public static void main(String[] args) {
        boolean testLlm = false;
        boolean testEmail = false;
        String targetEmail = null;
        boolean syncSeedSql = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--test-llm".equalsIgnoreCase(arg)) {
                testLlm = true;
            } else if ("--test-email".equalsIgnoreCase(arg)) {
                testEmail = true;
                if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                    targetEmail = args[++i];
                }
            } else if ("--sync-seed-sql".equalsIgnoreCase(arg)) {
                syncSeedSql = true;
            } else if ("--all".equalsIgnoreCase(arg)) {
                testLlm = true;
                testEmail = true;
            }
        }

        System.out.println("=====================================================================");
        System.out.println(" CHATCONNECT — COMMON PACKAGE SELF-TEST");
        System.out.println("=====================================================================");

        boolean allCorePassed = true;
        allCorePassed &= testConfigManager();
        allCorePassed &= testPasswordUtil();
        allCorePassed &= testSeedHashesInSql(syncSeedSql);
        allCorePassed &= testCryptoUtil();
        allCorePassed &= testDBConnection();

        if (testLlm) {
            allCorePassed &= testLlmService();
        } else {
            System.out.println("\n[5/6] LlmService: BỎ QUA (thêm cờ --test-llm để kiểm thử gọi LLM API thật).");
        }

        if (testEmail) {
            allCorePassed &= testEmailService(targetEmail);
        } else {
            System.out.println("\n[6/6] EmailService: BỎ QUA (thêm cờ --test-email [email] để gửi thử email SMTP thật).");
        }

        System.out.println("\n=====================================================================");
        if (allCorePassed) {
            System.out.println(" KẾT QUẢ TỔNG THỂ: OK — Tất cả bài kiểm thử đã thực thi đều ĐẠT!");
        } else {
            System.out.println(" KẾT QUẢ TỔNG THỂ: CÓ LỖI — Vui lòng xem chi tiết các mục [FAIL] ở trên.");
        }
        System.out.println("=====================================================================");
        if (!allCorePassed) {
            System.exit(1);
        }
    }

    private static boolean testConfigManager() {
        System.out.println("\n[1/6] Kiểm thử ConfigManager...");
        try {
            Path loadedPath = ConfigManager.getLoadedConfigPath();
            System.out.println("  - File config đang dùng : " + loadedPath);
            System.out.println("  - db.url                : " + ConfigManager.getDbUrl());
            System.out.println("  - db.user               : " + ConfigManager.getDbUser());
            System.out.println("  - server                : " + ConfigManager.getServerHost() + ":" + ConfigManager.getServerPort());
            System.out.println("  - mail.configured       : " + ConfigManager.isMailConfigured()
                    + " (" + ConfigManager.getMailHost() + ":" + ConfigManager.getMailPort() + ")");
            System.out.println("  - llm.configured        : " + ConfigManager.isLlmConfigured()
                    + " (model=" + ConfigManager.getLlmModel() + ")");
            System.out.println("  => [OK] ConfigManager hoạt động chính xác.");
            return true;
        } catch (Throwable e) {
            System.out.println("  => [FAIL] ConfigManager lỗi: " + e.getMessage());
            return false;
        }
    }

    private static boolean testPasswordUtil() {
        System.out.println("\n[2/6] Kiểm thử PasswordUtil (PBKDF2WithHmacSHA256)...");
        try {
            String samplePass = "ChatConnect@2026";
            String hash1 = PasswordUtil.hashPassword(samplePass);
            String hash2 = PasswordUtil.hashPassword(samplePass);

            assertTrue(!hash1.equals(hash2), "Hai lần hash cùng mật khẩu phải khác nhau do salt ngẫu nhiên.");
            assertTrue(hash1.startsWith("PBKDF2$65536$"), "Định dạng hash phải bắt đầu bằng PBKDF2$65536$.");
            assertTrue(PasswordUtil.verifyPassword(samplePass, hash1), "Xác thực mật khẩu đúng phải trả về true.");
            assertTrue(PasswordUtil.verifyPassword(samplePass, hash2), "Xác thực hash thứ 2 phải trả về true.");
            assertTrue(!PasswordUtil.verifyPassword("WrongPass123", hash1), "Mật khẩu sai phải trả về false.");
            assertTrue(!PasswordUtil.verifyPassword(samplePass, "invalid-format"), "Hash sai định dạng phải trả về false.");

            String randomPwd = PasswordUtil.generateRandomPassword(12);
            assertTrue(randomPwd.length() == 12, "Mật khẩu ngẫu nhiên phải đúng độ dài 12.");
            String randomHash = PasswordUtil.hashPassword(randomPwd);
            assertTrue(PasswordUtil.verifyPassword(randomPwd, randomHash), "Mật khẩu ngẫu nhiên phải verify thành công.");

            System.out.println("  - Sample hash           : " + hash1);
            System.out.println("  - Random password (12)  : " + randomPwd);
            System.out.println("  => [OK] PasswordUtil hoạt động chính xác.");
            return true;
        } catch (Throwable e) {
            System.out.println("  => [FAIL] PasswordUtil lỗi: " + e.getMessage());
            return false;
        }
    }

    private static boolean testSeedHashesInSql(boolean syncSeedSql) {
        System.out.println("\n[2b/6] Kiểm tra đồng bộ hash mật khẩu seed trong script/chat_app.sql...");
        Path sqlPath = resolveChatAppSqlPath();
        if (sqlPath == null) {
            System.out.println("  - Không tìm thấy file script/chat_app.sql (bỏ qua bước kiểm tra file SQL).");
            return true;
        }

        try {
            String sqlContent = Files.readString(sqlPath, StandardCharsets.UTF_8);

            if (syncSeedSql) {
                String updatedSql = sqlContent;
                for (Map.Entry<String, String> entry : SEED_DEMO_PASSWORDS.entrySet()) {
                    String username = entry.getKey();
                    String rawPassword = entry.getValue();
                    String newHash = PasswordUtil.hashPassword(rawPassword);

                    Pattern pattern = Pattern.compile(
                            "(\\('" + Pattern.quote(username) + "',\\s*')([^']+)(')"
                    );
                    Matcher matcher = pattern.matcher(updatedSql);
                    if (!matcher.find()) {
                        throw new IllegalStateException("Không tìm thấy tài khoản seed '" + username + "' trong " + sqlPath);
                    }
                    updatedSql = matcher.replaceFirst(Matcher.quoteReplacement(matcher.group(1) + newHash + matcher.group(3)));
                }
                Files.writeString(sqlPath, updatedSql, StandardCharsets.UTF_8);
                sqlContent = updatedSql;
                System.out.println("  - Đã cập nhật hash mật khẩu mới vào: " + sqlPath);
            }

            int verifiedCount = 0;
            for (Map.Entry<String, String> entry : SEED_DEMO_PASSWORDS.entrySet()) {
                String username = entry.getKey();
                String rawPassword = entry.getValue();

                Pattern pattern = Pattern.compile(
                        "\\('" + Pattern.quote(username) + "',\\s*'([^']+)'"
                );
                Matcher matcher = pattern.matcher(sqlContent);
                if (!matcher.find()) {
                    throw new IllegalStateException("Không tìm thấy dòng INSERT cho user '" + username + "' trong " + sqlPath);
                }
                String storedHash = matcher.group(1);
                if (!PasswordUtil.verifyPassword(rawPassword, storedHash)) {
                    throw new IllegalStateException(
                            "Hash của user '" + username + "' trong script/chat_app.sql KHÔNG khớp với mật khẩu mẫu '" + rawPassword + "'!");
                }
                verifiedCount++;
            }

            System.out.println("  - Đã xác thực khớp 100% hash mật khẩu cho " + verifiedCount + "/" + SEED_DEMO_PASSWORDS.size()
                    + " tài khoản seed trong " + sqlPath.getFileName() + ".");
            System.out.println("  => [OK] Hash seed trong script/chat_app.sql hoàn toàn đồng bộ với PasswordUtil.");
            return true;
        } catch (Throwable e) {
            System.out.println("  => [FAIL] Lỗi kiểm tra/đồng bộ script/chat_app.sql: " + e.getMessage());
            return false;
        }
    }

    private static boolean testCryptoUtil() {
        System.out.println("\n[3/6] Kiểm thử CryptoUtil (RSA-2048 + AES-256-GCM E2EE)...");
        try {
            // 1. Sinh cặp khóa RSA-2048 cho 2 thành viên Alice & Bob
            KeyPair aliceKeys = CryptoUtil.generateRsaKeyPair();
            KeyPair bobKeys = CryptoUtil.generateRsaKeyPair();

            String alicePubBase64 = CryptoUtil.encodePublicKey(aliceKeys.getPublic());
            String bobPubBase64 = CryptoUtil.encodePublicKey(bobKeys.getPublic());

            // 2. Mã hóa / giải mã Private Key theo mật khẩu user
            CryptoUtil.ProtectedPrivateKey aliceProtected =
                    CryptoUtil.encryptPrivateKey(aliceKeys.getPrivate(), "user123");
            PrivateKey aliceUnlocked = CryptoUtil.decryptPrivateKey(
                    aliceProtected.getEncryptedPrivateKey(), aliceProtected.getSalt(), "user123");
            assertTrue(Arrays.equals(aliceKeys.getPrivate().getEncoded(), aliceUnlocked.getEncoded()),
                    "PrivateKey giải mã phải khớp 100% với khóa gốc.");

            // Xác nhận giải mã bằng mật khẩu sai phải bị từ chối
            boolean wrongPasswordRejected = false;
            try {
                CryptoUtil.decryptPrivateKey(aliceProtected.getEncryptedPrivateKey(), aliceProtected.getSalt(), "sai_mat_khau");
            } catch (GeneralSecurityException expected) {
                wrongPasswordRejected = true;
            }
            assertTrue(wrongPasswordRejected, "Giải mã PrivateKey với mật khẩu sai bắt buộc phải thất bại.");

            // Kiểm tra mã hóa lại PrivateKey khi đổi mật khẩu (U4)
            CryptoUtil.ProtectedPrivateKey reEncrypted = CryptoUtil.reEncryptPrivateKey(aliceUnlocked, "newPass456!");
            PrivateKey aliceUnlockedNew = CryptoUtil.decryptPrivateKey(
                    reEncrypted.getEncryptedPrivateKey(), reEncrypted.getSalt(), "newPass456!");
            assertTrue(Arrays.equals(aliceKeys.getPrivate().getEncoded(), aliceUnlockedNew.getEncoded()),
                    "PrivateKey sau khi reEncrypt phải mở khóa được bằng mật khẩu mới.");

            // 3. Sinh khóa nhóm AES-256 (v1), bọc bằng RSA cho Alice & Bob, rồi mở khóa lại
            SecretKey groupKeyV1 = CryptoUtil.generateAesGroupKey();
            String wrappedForAlice = CryptoUtil.wrapGroupKey(groupKeyV1, alicePubBase64);
            String wrappedForBob = CryptoUtil.wrapGroupKey(groupKeyV1, bobPubBase64);

            SecretKey aliceGroupKey = CryptoUtil.unwrapGroupKey(wrappedForAlice, aliceUnlockedNew);
            SecretKey bobGroupKey = CryptoUtil.unwrapGroupKey(wrappedForBob, bobKeys.getPrivate());
            assertTrue(Arrays.equals(groupKeyV1.getEncoded(), aliceGroupKey.getEncoded()),
                    "Khóa nhóm mở bởi Alice phải khớp khóa gốc.");
            assertTrue(Arrays.equals(groupKeyV1.getEncoded(), bobGroupKey.getEncoded()),
                    "Khóa nhóm mở bởi Bob phải khớp khóa gốc.");

            // 4. Mã hóa / giải mã tin nhắn tiếng Việt có dấu + emoji
            String vietnameseMsg = "Xin chào nhóm Đồ án Java! Kiểm thử mã hóa đầu cuối E2EE tiếng Việt có dấu 🔐🚀";
            CryptoUtil.EncryptedPayload payloadV1 = CryptoUtil.encryptMessage(vietnameseMsg, aliceGroupKey);
            assertTrue(!payloadV1.getCiphertext().contains("Xin chào"),
                    "Ciphertext không được chứa plaintext.");
            String decryptedByBob = CryptoUtil.decryptMessage(payloadV1.getCiphertext(), payloadV1.getIv(), bobGroupKey);
            assertTrue(vietnameseMsg.equals(decryptedByBob),
                    "Tin nhắn giải mã tiếng Việt phải khớp tuyệt đối với bản gốc.");

            // 5. Mô phỏng xoay khóa (Key Rotation v2) khi xóa Bob khỏi nhóm
            SecretKey groupKeyV2 = CryptoUtil.generateAesGroupKey();
            CryptoUtil.EncryptedPayload payloadV2 = CryptoUtil.encryptMessage("Tin nhắn bí mật sau khi xoay khóa v2", groupKeyV2);
            boolean oldKeyRejected = false;
            try {
                CryptoUtil.decryptMessage(payloadV2, bobGroupKey);
            } catch (GeneralSecurityException expected) {
                oldKeyRejected = true;
            }
            assertTrue(oldKeyRejected, "Khóa cũ v1 không được phép giải mã tin nhắn v2.");
            String decryptedV2 = CryptoUtil.decryptMessage(payloadV2, groupKeyV2);
            assertTrue("Tin nhắn bí mật sau khi xoay khóa v2".equals(decryptedV2),
                    "Khóa mới v2 phải giải mã chính xác tin nhắn v2.");

            System.out.println("  - Plaintext             : " + vietnameseMsg);
            System.out.println("  - IV (Base64)           : " + payloadV1.getIv());
            System.out.println("  - Ciphertext (Base64)   : " + truncate(payloadV1.getCiphertext(), 56));
            System.out.println("  - Decrypted             : " + decryptedByBob);
            System.out.println("  => [OK] CryptoUtil (RSA-2048, PrivateKey PBE, AES-256-GCM, Key Rotation) ĐẠT.");
            return true;
        } catch (Throwable e) {
            System.out.println("  => [FAIL] CryptoUtil lỗi: " + e.getMessage());
            e.printStackTrace(System.out);
            return false;
        }
    }

    private static boolean testDBConnection() {
        System.out.println("\n[4/6] Kiểm thử DBConnection (PostgreSQL JDBC)...");
        try {
            String details = DBConnection.testConnectionDetailed();
            boolean ok = DBConnection.testConnection();
            assertTrue(ok, "DBConnection.testConnection() trả về false.");
            System.out.println("  - Kết nối thành công    : " + details);

            // Kiểm tra tài khoản seed trong DB nếu đã chạy script/chat_app.sql
            try (Connection conn = DBConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "SELECT username, password_hash FROM users WHERE username IN ('admin', 'an_nguyen') AND deleted_at IS NULL");
                 ResultSet rs = ps.executeQuery()) {
                int dbVerified = 0;
                while (rs.next()) {
                    String uname = rs.getString("username");
                    String hash = rs.getString("password_hash");
                    String expectedPass = SEED_DEMO_PASSWORDS.get(uname);
                    if (expectedPass != null && PasswordUtil.verifyPassword(expectedPass, hash)) {
                        dbVerified++;
                    } else {
                        System.out.println("  - [WARN] Hash trong DB cho user '" + uname + "' không khớp mật khẩu mẫu!");
                    }
                }
                System.out.println("  - Xác thực tài khoản seed trong DB: " + dbVerified + " tài khoản khớp.");
            }

            System.out.println("  => [OK] DBConnection hoạt động chính xác.");
            return true;
        } catch (Throwable e) {
            System.out.println("  => [FAIL] DBConnection lỗi: " + e.getMessage());
            return false;
        }
    }

    private static boolean testLlmService() {
        System.out.println("\n[5/6] Kiểm thử LlmService (gọi API LLM thật)...");
        try {
            List<String> context = Arrays.asList(
                    "Bình: Chào An, tối nay 8h nhóm mình họp bàn về phần mã hóa E2EE nhé?",
                    "Dũng: Mình rảnh lúc 8h nha, để mình chuẩn bị sẵn slide demo."
            );
            List<String> replies = LlmService.suggestReplies(context);
            assertTrue(!replies.isEmpty(), "suggestReplies phải trả về ít nhất 1 gợi ý.");
            System.out.println("  - Gợi ý phản hồi nhanh (" + replies.size() + " câu):");
            for (int i = 0; i < replies.size(); i++) {
                System.out.println("      " + (i + 1) + ". " + replies.get(i));
            }

            String rewritten = LlmService.rewriteMessage(
                    "chiều nay họp lúc mấy giờ bạn ơi gửi mình link với",
                    "Trang trọng & Chuyên nghiệp (Formal)"
            );
            assertTrue(!rewritten.isBlank(), "rewriteMessage không được trả về rỗng.");
            System.out.println("  - Viết lại (Formal)     : " + rewritten);
            System.out.println("  => [OK] LlmService gọi API thành công.");
            return true;
        } catch (Throwable e) {
            System.out.println("  => [FAIL] LlmService lỗi: " + e.getMessage());
            return false;
        }
    }

    private static boolean testEmailService(String targetEmail) {
        System.out.println("\n[6/6] Kiểm thử EmailService (gửi email SMTP thật)...");
        try {
            String recipient = (targetEmail != null && !targetEmail.isBlank())
                    ? targetEmail.trim()
                    : ConfigManager.getMailUser();
            String tempPass = PasswordUtil.generateRandomPassword(10);
            EmailService.sendPasswordResetEmail(recipient, "an_nguyen", tempPass);
            System.out.println("  - Đã gửi email test tới : " + recipient);
            System.out.println("  - Mật khẩu tạm trong mail: " + tempPass);
            System.out.println("  => [OK] EmailService gửi SMTP thành công.");
            return true;
        } catch (Throwable e) {
            System.out.println("  => [FAIL] EmailService lỗi: " + e.getMessage());
            return false;
        }
    }

    private static Path resolveChatAppSqlPath() {
        Path configDir = ConfigManager.getLoadedConfigPath().getParent();
        List<Path> candidates = Arrays.asList(
                configDir != null ? configDir.resolve("script").resolve("chat_app.sql") : null,
                Paths.get("script", "chat_app.sql"),
                Paths.get("Java-final-project", "script", "chat_app.sql")
        );
        for (Path p : candidates) {
            if (p != null && Files.isRegularFile(p)) {
                return p.toAbsolutePath().normalize();
            }
        }
        return null;
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static String truncate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen) + "...";
    }
}
